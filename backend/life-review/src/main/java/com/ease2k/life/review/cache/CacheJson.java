package com.ease2k.life.review.cache;

import com.fasterxml.jackson.annotation.JsonInclude;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * Redis 沿用本地时区的毫秒时间戳，独立于 HTTP 的日期格式和字段隐藏规则。
 */
final class CacheJson {
    static final JsonMapper MAPPER = JsonMapper.builder()
            .disable(MapperFeature.USE_ANNOTATIONS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .changeDefaultPropertyInclusion(v -> v.withValueInclusion(JsonInclude.Include.NON_NULL))
            .addModule(new SimpleModule()
                    .addSerializer(LocalDateTime.class, new MillisWriter())
                    .addDeserializer(LocalDateTime.class, new MillisReader()))
            .build();

    /**
     * 只共享配置完成的映射器。
     */
    private CacheJson() {}

    /**
     * 旧版读取方按毫秒数解析缓存时间。
     */
    private static final class MillisWriter extends ValueSerializer<LocalDateTime> {
        /**
         * 按进程时区转换为时间戳。
         * @param value 业务时间
         * @param generator 缓存输出
         * @param context 序列化上下文
         */
        @Override
        public void serialize(LocalDateTime value, JsonGenerator generator, SerializationContext context) {
            generator.writeNumber(value.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        }
    }

    /**
     * 读取历史缓存中的毫秒时间戳。
     */
    private static final class MillisReader extends ValueDeserializer<LocalDateTime> {
        /**
         * 在与写入端一致的进程时区恢复本地时间。
         * @param parser 缓存输入
         * @param context 反序列化上下文
         * @return 业务时间
         */
        @Override
        public LocalDateTime deserialize(JsonParser parser, DeserializationContext context) {
            return LocalDateTime.ofInstant(Instant.ofEpochMilli(parser.getLongValue()), ZoneId.systemDefault());
        }
    }
}
