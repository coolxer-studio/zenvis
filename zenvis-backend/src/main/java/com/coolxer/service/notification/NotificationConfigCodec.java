package com.coolxer.service.notification;

import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 通知配置与变量 JSON 编解码。
 */
@Component
public class NotificationConfigCodec {

    private static final TypeReference<LinkedHashMap<String, Object>> CONFIG_TYPE =
            new TypeReference<>() {
            };
    private static final TypeReference<LinkedHashMap<String, String>> VARIABLE_TYPE =
            new TypeReference<>() {
            };

    private final ObjectMapper objectMapper;
    private final NotificationSecretCipher secretCipher;

    public NotificationConfigCodec(ObjectMapper objectMapper,
                                   NotificationSecretCipher secretCipher) {
        this.objectMapper = objectMapper;
        this.secretCipher = secretCipher;
    }

    public Map<String, Object> decode(String ciphertext) {
        String json = secretCipher.decrypt(ciphertext);
        try {
            Map<String, Object> config = objectMapper.readValue(json, CONFIG_TYPE);
            return config == null ? new LinkedHashMap<>() : config;
        } catch (JsonProcessingException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知配置内容损坏");
        }
    }

    public String encode(Map<String, Object> config) {
        try {
            return secretCipher.encrypt(objectMapper.writeValueAsString(
                    config == null ? Map.of() : config));
        } catch (JsonProcessingException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知配置序列化失败");
        }
    }

    public Map<String, String> decodeVariables(String json) {
        if (json == null || json.isBlank()) {
            return new LinkedHashMap<>();
        }
        try {
            Map<String, String> variables = objectMapper.readValue(json, VARIABLE_TYPE);
            return variables == null ? new LinkedHashMap<>() : variables;
        } catch (JsonProcessingException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知变量内容损坏");
        }
    }

    public String encodeVariables(Map<String, String> variables) {
        try {
            return objectMapper.writeValueAsString(variables == null ? Map.of() : variables);
        } catch (JsonProcessingException e) {
            throw new ApiException(ResultCodeEnum.INNER_ERROR.getCode(), "通知变量序列化失败");
        }
    }
}
