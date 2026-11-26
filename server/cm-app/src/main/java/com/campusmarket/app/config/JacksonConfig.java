package com.campusmarket.app.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jsr310.deser.LocalDateTimeDeserializer;
import com.fasterxml.jackson.datatype.jsr310.ser.LocalDateTimeSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JSON 序列化约定（与 document/api/06 §1.6 一致）。
 *
 * <p>三条必须全局生效、不许各 DTO 自己写注解的规则：
 * <ol>
 *   <li><b>Long → String</b>：雪花/自增 ID 超过 2^53 后，JS 的 {@code Number} 会丢精度，
 *       {@code 1234567890123456789} 到了前端变成 {@code ...789000}，用这个 ID 去请求详情就是 404。</li>
 *   <li><b>BigDecimal → String（两位小数）</b>：金额必须 {@code "45.00"} 而不是 {@code 45} 或
 *       {@code 45.000000001}。前端拿 number 做展示要自己 {@code toFixed}，一旦某处忘了就会
 *       出现「¥45」与「¥45.00」混排；更糟的是浮点参与计算会引入误差。</li>
 *   <li><b>LocalDateTime → "yyyy-MM-dd HH:mm:ss"</b>：前端拿到 13 位时间戳还要自己格式化，
 *       且手机时区一改就错，不如直接给人能看的字符串。</li>
 * </ol>
 *
 * <p><b>注意 {@link Long#TYPE} 也注册了 ToString，所以「计数」不能用 {@code long}</b>——
 * 必须用 {@code int}。这条已经踩过一次：{@code onSaleCount} 与 {@code total} 都曾被序列化成
 * {@code "0"}、{@code "3"}，前端 {@code count > 0} 静默失效。数量上限是 int 量级，
 * 没有任何理由用 long。
 */
@Configuration
public class JacksonConfig {

    public static final String DATE_TIME_PATTERN = "yyyy-MM-dd HH:mm:ss";

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer campusMarketJacksonCustomizer() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern(DATE_TIME_PATTERN);
        return builder -> builder
                // ID 精度：只有 Long 转字符串，int/Integer 仍是数字（数量、状态码要用数字）
                .serializerByType(Long.class, ToStringSerializer.instance)
                .serializerByType(Long.TYPE, ToStringSerializer.instance)
                .serializerByType(BigDecimal.class, MoneySerializer.INSTANCE)
                .serializers(new LocalDateTimeSerializer(formatter))
                .deserializers(new LocalDateTimeDeserializer(formatter))
                .featuresToDisable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    }

    /**
     * 金额序列化：固定两位小数的字符串。
     *
     * <p>{@code HALF_UP} 而不是 {@code DOWN}：库里是 {@code DECIMAL(10,2)}，读到的一定是两位，
     * 这里做 scale 只是兜底（例如某处算出了 {@code 45.5}）。真要出现三位小数，
     * 四舍五入比截断更符合用户对「金额」的直觉。
     */
    static final class MoneySerializer extends JsonSerializer<BigDecimal> {

        static final MoneySerializer INSTANCE = new MoneySerializer();

        @Override
        public void serialize(BigDecimal value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            if (value == null) {
                gen.writeNull();
                return;
            }
            gen.writeString(value.setScale(2, RoundingMode.HALF_UP).toPlainString());
        }
    }
}
