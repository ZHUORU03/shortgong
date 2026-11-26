package com.campusmarket.app.support.image;

import com.campusmarket.common.api.ErrorCode;
import com.campusmarket.common.exception.BizException;
import com.drew.imaging.ImageMetadataReader;
import com.drew.metadata.Metadata;
import com.drew.metadata.exif.ExifIFD0Directory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageInputStream;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Iterator;

/**
 * 图片处理：格式识别 → EXIF 转正 → 缩放 → 输出 JPEG（接口说明书 §1.9）。
 *
 * <p><b>为什么不信任扩展名</b>：{@link #detect} 只读文件头（magic number）。
 * 把 {@code shell.php} 改名成 {@code a.jpg} 传上来，靠扩展名判断会一路落到磁盘上；
 * 而 nginx 按扩展名回 {@code image/jpeg}，实际内容却不是图片，等于留了个上传点。
 *
 * <p><b>为什么统一转 JPEG</b>：目录里混着 webp/png/jpg 时，nginx 的 {@code expires} 与
 * content-type 都得额外配；而且 PNG 带 alpha 转 JPEG 会变黑底，必须在画布上先铺白。
 * 统一转 JPEG 后，图片服务只需要认一种格式。
 *
 * <p><b>必须按 EXIF Orientation 转正</b>：iPhone 竖拍的照片像素是横的，靠一个 EXIF 标记
 * 告诉浏览器转 90°，而我们重编码会丢掉这个标记——不处理的话，用户上传的竖图全部躺倒，
 * 这是肉眼可见的 bug，且只有真机拍照才复现（模拟器全是横图）。
 */
@Component
public class ImageProcessor {

    private static final Logger log = LoggerFactory.getLogger(ImageProcessor.class);

    /** 主图长边上限。再大对手机屏没有意义，只是浪费带宽与磁盘 */
    public static final int MAIN_MAX_EDGE = 1080;
    /** 缩略图长边上限，列表页用 */
    public static final int THUMB_MAX_EDGE = 360;
    private static final float JPEG_QUALITY = 0.82f;

    /**
     * 解码像素上限。5MB 的 PNG 可以解出 5 万×5 万（25 亿像素，约 10 GB 内存），
     * 不设上限就是一个 OOM 接口（-Xmx512m 下一个请求就能打死进程）。
     * 2400 万像素 ≈ 6000×4000，覆盖手机直出；小程序压缩后的图远小于此。
     */
    private static final long MAX_PIXELS = 24_000_000L;

    /** 支持的真实格式 */
    public enum ImageType {
        JPEG, PNG, WEBP
    }

    /**
     * @param main   主图（JPEG，长边 ≤ 1080）
     * @param thumb  缩略图（JPEG，长边 ≤ 360）
     * @param width  主图宽
     * @param height 主图高
     */
    public record Processed(byte[] main, byte[] thumb, int width, int height) {
    }

    // ------------------------------------------------------------ 格式识别

    /**
     * 按文件头判断真实类型，无法识别返回 {@code null}。
     *
     * <p>SVG **不在此列且必须拒绝**：SVG 是 XML，可以内嵌 {@code <script>}，
     * 一旦被浏览器按 image/svg+xml 渲染就是存储型 XSS。
     */
    public static ImageType detect(byte[] data) {
        if (data == null || data.length < 12) {
            return null;
        }
        // JPEG: FF D8 FF
        if ((data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return ImageType.JPEG;
        }
        // PNG: 89 50 4E 47 0D 0A 1A 0A
        if ((data[0] & 0xFF) == 0x89 && data[1] == 'P' && data[2] == 'N' && data[3] == 'G'
                && (data[4] & 0xFF) == 0x0D && (data[5] & 0xFF) == 0x0A
                && (data[6] & 0xFF) == 0x1A && (data[7] & 0xFF) == 0x0A) {
            return ImageType.PNG;
        }
        // WEBP: "RIFF" .... "WEBP"
        if (data[0] == 'R' && data[1] == 'I' && data[2] == 'F' && data[3] == 'F'
                && data[8] == 'W' && data[9] == 'E' && data[10] == 'B' && data[11] == 'P') {
            return ImageType.WEBP;
        }
        return null;
    }

    // ------------------------------------------------------------ 主流程

    /**
     * 处理上传图片。失败一律抛 {@link ErrorCode#FILE_TYPE_UNSUPPORTED} 或
     * {@link ErrorCode#UPLOAD_FAILED}，不把 ImageIO 的异常文案透给用户。
     */
    public Processed process(byte[] raw) {
        ImageType type = detect(raw);
        if (type == null) {
            throw new BizException(ErrorCode.FILE_TYPE_UNSUPPORTED);
        }

        BufferedImage source = readWithPixelGuard(raw);

        int orientation = readOrientation(raw, type);
        BufferedImage oriented = applyOrientation(source, orientation);

        BufferedImage mainImage = scaleToMaxEdge(oriented, MAIN_MAX_EDGE);
        BufferedImage thumbImage = scaleToMaxEdge(oriented, THUMB_MAX_EDGE);

        return new Processed(
                writeJpeg(mainImage),
                writeJpeg(thumbImage),
                mainImage.getWidth(),
                mainImage.getHeight());
    }

    /**
     * 先读宽高做像素数校验，再真正解码。
     *
     * <p>{@code reader.getWidth(0)} 只解析文件头，不解码像素，成本可忽略；
     * 直接 {@code ImageIO.read} 则已经吃掉了内存，防护就失效了。
     */
    private BufferedImage readWithPixelGuard(byte[] raw) {
        try (ImageInputStream iis = ImageIO.createImageInputStream(new ByteArrayInputStream(raw))) {
            if (iis == null) {
                throw new BizException(ErrorCode.FILE_TYPE_UNSUPPORTED);
            }
            Iterator<ImageReader> readers = ImageIO.getImageReaders(iis);
            if (!readers.hasNext()) {
                // 文件头认得但 ImageIO 没有对应 reader（例如 webp 依赖缺失）
                throw new BizException(ErrorCode.FILE_TYPE_UNSUPPORTED);
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(iis, true, true);
                int width = reader.getWidth(0);
                int height = reader.getHeight(0);
                if ((long) width * height > MAX_PIXELS) {
                    throw BizException.paramInvalid("图片尺寸过大，请压缩后再上传");
                }
                ImageReadParam param = reader.getDefaultReadParam();
                BufferedImage image = reader.read(0, param);
                if (image == null) {
                    throw new BizException(ErrorCode.FILE_TYPE_UNSUPPORTED);
                }
                return image;
            } finally {
                reader.dispose();
            }
        } catch (BizException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            log.warn("图片解码失败 len={}", raw.length, e);
            throw new BizException(ErrorCode.FILE_TYPE_UNSUPPORTED);
        }
    }

    // ------------------------------------------------------------ EXIF

    /**
     * 读 EXIF Orientation（1-8），无标记或读取失败返回 1（正常）。
     *
     * <p>只对 JPEG 有意义：PNG/WebP 没有 EXIF 方向标记，重编码也不会丢方向。
     * metadata-extractor 在非 JPEG 上会抛异常，直接按 1 处理，不影响上传。
     */
    private int readOrientation(byte[] raw, ImageType type) {
        if (type != ImageType.JPEG) {
            return 1;
        }
        try {
            Metadata metadata = ImageMetadataReader.readMetadata(new ByteArrayInputStream(raw));
            ExifIFD0Directory directory = metadata.getFirstDirectoryOfType(ExifIFD0Directory.class);
            if (directory == null || !directory.containsTag(ExifIFD0Directory.TAG_ORIENTATION)) {
                return 1;
            }
            int value = directory.getInt(ExifIFD0Directory.TAG_ORIENTATION);
            return value >= 1 && value <= 8 ? value : 1;
        } catch (Exception e) {
            log.debug("读取 EXIF 方向失败，按正常方向处理", e);
            return 1;
        }
    }

    /** 按 EXIF 方向角把像素转正；1 直接返回原图，不做无谓的拷贝 */
    private BufferedImage applyOrientation(BufferedImage src, int orientation) {
        if (orientation == 1) {
            return src;
        }
        int w = src.getWidth();
        int h = src.getHeight();
        boolean swap = orientation >= 5;
        int outW = swap ? h : w;
        int outH = swap ? w : h;

        AffineTransform t = new AffineTransform();
        switch (orientation) {
            case 2 -> { // 水平翻转
                t.scale(-1, 1);
                t.translate(-w, 0);
            }
            case 3 -> { // 旋转 180°
                t.translate(w, h);
                t.rotate(Math.PI);
            }
            case 4 -> { // 垂直翻转
                t.scale(1, -1);
                t.translate(0, -h);
            }
            case 5 -> { // 转置（顺时针 90° + 水平翻转）
                t.rotate(Math.PI / 2);
                t.scale(1, -1);
            }
            case 6 -> { // 顺时针 90°
                t.translate(h, 0);
                t.rotate(Math.PI / 2);
            }
            case 7 -> { // 反转置（逆时针 90° + 水平翻转）
                t.scale(-1, 1);
                t.translate(-h, 0);
                t.translate(0, w);
                t.rotate(-Math.PI / 2);
            }
            case 8 -> { // 逆时针 90°
                t.translate(0, w);
                t.rotate(-Math.PI / 2);
            }
            default -> {
                return src;
            }
        }
        BufferedImage dst = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, outW, outH);
            g.drawImage(src, t, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    // ------------------------------------------------------------ 缩放与编码

    /** 长边缩到 {@code maxEdge}；本来就小则只做一次「铺白底 + 转 RGB」，不放大 */
    private BufferedImage scaleToMaxEdge(BufferedImage src, int maxEdge) {
        int w = src.getWidth();
        int h = src.getHeight();
        int longEdge = Math.max(w, h);
        double ratio = longEdge > maxEdge ? (double) maxEdge / longEdge : 1.0;
        int outW = Math.max(1, (int) Math.round(w * ratio));
        int outH = Math.max(1, (int) Math.round(h * ratio));

        // 必须用 TYPE_INT_RGB 画布并铺白底：PNG 的透明区域直接写 JPEG 会变成黑块
        BufferedImage dst = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = dst.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, outW, outH);
            // 双线性足够：目标是 1080 长边，缩得不多，双三次只多耗 CPU
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.drawImage(src, 0, 0, outW, outH, null);
        } finally {
            g.dispose();
        }
        return dst;
    }

    private byte[] writeJpeg(BufferedImage image) {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream(64 * 1024);
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(JPEG_QUALITY);
            writer.write(null, new IIOImage(image, null, null), param);
            return out.toByteArray();
        } catch (IOException e) {
            log.error("JPEG 编码失败 {}x{}", image.getWidth(), image.getHeight(), e);
            throw new BizException(ErrorCode.UPLOAD_FAILED);
        } finally {
            writer.dispose();
        }
    }
}
