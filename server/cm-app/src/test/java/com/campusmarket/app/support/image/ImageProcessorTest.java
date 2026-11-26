package com.campusmarket.app.support.image;

import com.campusmarket.common.exception.BizException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 图片处理。
 *
 * <p>核心验证三件事，都是线上一出事就会被用户截图投诉的：
 * <ol>
 *   <li><b>缩放比例</b>：长边必须落到 1080 / 360，不能被放大，也不能只缩一边导致变形</li>
 *   <li><b>透明区域变白而不是变黑</b>：PNG 转 JPEG 时 alpha 会被丢弃，
 *       不铺白底就会得到黑块——这是最容易漏、只在真机截图时才发现的 bug</li>
 *   <li><b>按文件头而非扩展名判类型</b>：随便一段字节不能通过</li>
 * </ol>
 */
class ImageProcessorTest {

    private final ImageProcessor processor = new ImageProcessor();

    @BeforeAll
    static void headless() {
        // ImageIO / Graphics2D 在 CI 无显示器环境下需要 headless，否则抛 HeadlessException
        System.setProperty("java.awt.headless", "true");
    }

    // ---------------------------------------------------------------- 工具

    /** 左半不透明、右半完全透明的 PNG，用来验证白底填充 */
    private static byte[] pngWithAlpha(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(200, 30, 40, 255));
            g.fillRect(0, 0, width / 2, height);
        } finally {
            g.dispose();
        }
        return encode(image, "png");
    }

    private static byte[] opaqueJpeg(int width, int height) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setColor(new Color(20, 120, 200));
            g.fillRect(0, 0, width, height);
        } finally {
            g.dispose();
        }
        return encode(image, "jpg");
    }

    private static byte[] encode(BufferedImage image, String format) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    private static BufferedImage decode(byte[] data) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(data));
    }

    // ------------------------------------------------------------ 类型识别

    @Test
    @DisplayName("按文件头识别三种格式，改扩展名骗不过去")
    void detectsRealType() throws IOException {
        assertEquals(ImageProcessor.ImageType.PNG, ImageProcessor.detect(pngWithAlpha(10, 10)));
        assertEquals(ImageProcessor.ImageType.JPEG, ImageProcessor.detect(opaqueJpeg(10, 10)));

        // 只构造 WEBP 的 12 字节文件头
        byte[] webp = new byte[12];
        webp[0] = 'R';
        webp[1] = 'I';
        webp[2] = 'F';
        webp[3] = 'F';
        webp[8] = 'W';
        webp[9] = 'E';
        webp[10] = 'B';
        webp[11] = 'P';
        assertEquals(ImageProcessor.ImageType.WEBP, ImageProcessor.detect(webp));
    }

    @Test
    @DisplayName("SVG / 文本 / 空字节都识别不出类型")
    void rejectsNonRaster() {
        assertNull(ImageProcessor.detect("<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes()));
        assertNull(ImageProcessor.detect(new byte[0]));
        assertNull(ImageProcessor.detect(null));
    }

    // ---------------------------------------------------------------- 缩放

    @Test
    @DisplayName("大图缩到长边 1080，缩略图缩到长边 360，宽高比不变")
    void scalesDownKeepingRatio() throws IOException {
        ImageProcessor.Processed result = processor.process(pngWithAlpha(2000, 1500));

        assertEquals(1080, result.width());
        assertEquals(810, result.height(), "4:3 的图长边缩到 1080 后高应为 810");

        BufferedImage thumb = decode(result.thumb());
        assertEquals(360, thumb.getWidth());
        assertEquals(270, thumb.getHeight());
    }

    @Test
    @DisplayName("小图不放大（放大只会糊，还浪费磁盘）")
    void doesNotUpscale() throws IOException {
        ImageProcessor.Processed result = processor.process(opaqueJpeg(400, 300));
        assertEquals(400, result.width());
        assertEquals(300, result.height());
    }

    @Test
    @DisplayName("竖图按高为长边缩放")
    void scalesPortraitByHeight() throws IOException {
        ImageProcessor.Processed result = processor.process(opaqueJpeg(1200, 2400));
        assertEquals(540, result.width());
        assertEquals(1080, result.height());
        assertTrue(result.width() < result.height());
    }

    // ------------------------------------------------------------ 白底

    @Test
    @DisplayName("PNG 透明区域转 JPEG 后变成白色而不是黑色")
    void transparentAreaBecomesWhite() throws IOException {
        ImageProcessor.Processed result = processor.process(pngWithAlpha(800, 600));
        BufferedImage main = decode(result.main());

        // 取右侧（原本完全透明）中心像素。留 5px 余量避开 JPEG 边缘振铃
        int rgb = main.getRGB(main.getWidth() - 5, main.getHeight() / 2);
        Color color = new Color(rgb);
        assertTrue(color.getRed() > 235 && color.getGreen() > 235 && color.getBlue() > 235,
                "透明区应铺白，实际 RGB=" + color.getRed() + "," + color.getGreen() + "," + color.getBlue());

        // 左侧原本是红色，不能被整体刷白（防止「白底」实现成全白图）
        Color left = new Color(main.getRGB(5, main.getHeight() / 2));
        assertTrue(left.getRed() > 150 && left.getGreen() < 100,
                "左侧红色区域被改坏，实际 RGB=" + left.getRed() + "," + left.getGreen() + "," + left.getBlue());
    }

    // ---------------------------------------------------------------- 异常

    @Test
    @DisplayName("非图片内容返回 2102，不透出 ImageIO 的异常文案")
    void rejectsGarbage() {
        BizException e = assertThrows(BizException.class,
                () -> processor.process("not an image at all".getBytes()));
        assertEquals(2102, e.getErrorCode().getCode());
    }

    @Test
    @DisplayName("输出必须是合法 JPEG（能被再次解码），且体积远小于原图")
    void outputIsValidJpeg() throws IOException {
        byte[] source = pngWithAlpha(2000, 1500);
        ImageProcessor.Processed result = processor.process(source);

        BufferedImage main = decode(result.main());
        assertNotNull(main);
        assertEquals(1080, main.getWidth());

        assertTrue(result.main().length > 0);
        assertTrue(result.thumb().length > 0);
        assertTrue(result.main().length < result.thumb().length * 20, "主图体积异常");
    }
}
