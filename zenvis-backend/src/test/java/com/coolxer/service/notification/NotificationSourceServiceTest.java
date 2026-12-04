package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import com.coolxer.dao.mysql.repository.NotificationSourceRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.system.dto.NotificationSourceDto;
import com.coolxer.model.system.dto.NotificationSourceSearchDto;
import com.coolxer.model.system.vo.NotificationSourceVo;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageImpl;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationSourceServiceTest {

    private static final String KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private NotificationSourceRepository sourceRepository;
    private NotificationMessageRepository messageRepository;
    private NotificationChannelService channelService;
    private NotificationConfigCodec configCodec;
    private NotificationSourceService service;

    @BeforeEach
    void setUp() {
        sourceRepository = mock(NotificationSourceRepository.class);
        messageRepository = mock(NotificationMessageRepository.class);
        channelService = mock(NotificationChannelService.class);
        ObjectMapper objectMapper = new ObjectMapper();
        NotificationUrlValidator urlValidator = new NotificationUrlValidator(false);
        NotificationChannelConfig channelConfig = new NotificationChannelConfig(urlValidator, objectMapper);
        configCodec = new NotificationConfigCodec(objectMapper,
                new NotificationSecretCipher(KEY));
        service = new NotificationSourceService(sourceRepository, messageRepository,
                channelConfig, configCodec, channelService,
                new NotificationLinkRenderer("https://zenvis.example.com"),
                new NotificationTriggerUrlResolver("https://zenvis.example.com"));
    }

    @Test
    void createsEncryptedSource() {
        when(sourceRepository.findByName("邮件告警")).thenReturn(Optional.empty());
        when(sourceRepository.save(any(NotificationSource.class))).thenAnswer(invocation -> {
            NotificationSource source = invocation.getArgument(0);
            source.setId(1);
            return source;
        });

        NotificationSource created = service.create(emailDto("邮件告警", "old-password"));

        assertThat(created.getId()).isEqualTo(1);
        assertThat(created.getConfigCiphertext()).startsWith("v1:")
                .doesNotContain("old-password")
                .doesNotContain("smtp.example.com");
        Map<String, Object> decoded = configCodec.decode(created.getConfigCiphertext());
        assertThat(decoded.get("password")).isEqualTo("old-password");
        assertThat(decoded.get("smtp_host")).isEqualTo("smtp.example.com");
    }

    @Test
    void rejectsDuplicateName() {
        when(sourceRepository.findByName("邮件告警"))
                .thenReturn(Optional.of(source(9)));

        assertThatThrownBy(() -> service.create(emailDto("邮件告警", "secret")))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("已存在");
    }

    @Test
    void reusesMaskedPasswordWhenUpdating() {
        Map<String, Object> original = Map.of(
                "smtp_host", "smtp.example.com",
                "smtp_port", 25,
                "username", "robot@example.com",
                "password", "old-password",
                "from_address", "robot@example.com",
                "to_addresses", List.of("a@example.com"),
                "cc_addresses", List.of(),
                "security_mode", "STARTTLS");
        NotificationSource existing = new NotificationSource()
                .setName("邮件告警")
                .setType(NotificationChannelType.EMAIL)
                .setConfigCiphertext(configCodec.encode(original))
                .setEnabled(true);
        existing.setId(1);
        when(sourceRepository.findById(1)).thenReturn(Optional.of(existing));
        when(sourceRepository.findByNameAndIdNot("邮件告警", 1)).thenReturn(Optional.empty());
        when(sourceRepository.save(any(NotificationSource.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        NotificationSourceDto dto = emailDto("邮件告警", "******");
        assertThat(service.update(1, dto)).isTrue();

        assertThat(configCodec.decode(existing.getConfigCiphertext()).get("password"))
                .isEqualTo("old-password");
    }

    @Test
    void masksConfigInView() {
        NotificationSource source = new NotificationSource()
                .setName("邮件告警")
                .setType(NotificationChannelType.EMAIL)
                .setConfigCiphertext(configCodec.encode(Map.of(
                        "smtp_host", "smtp.example.com",
                        "smtp_port", 25,
                        "password", "old-password",
                        "from_address", "robot@example.com",
                        "to_addresses", List.of("a@example.com"),
                        "security_mode", "STARTTLS")));
        source.setId(1);
        when(sourceRepository.findById(1)).thenReturn(Optional.of(source));

        NotificationSourceVo vo = service.info(1);

        assertThat(vo.getConfig().get("password")).isEqualTo("******");
    }

    @Test
    void failsPendingMessagesWhenDeletingSource() {
        NotificationSource source = new NotificationSource().setName("删除测试");
        source.setId(7);
        when(sourceRepository.findById(7)).thenReturn(Optional.of(source));

        service.delete(7);

        verify(messageRepository).failBySource(eq(7),
                eq(List.of(NotificationMessageStatus.PENDING, NotificationMessageStatus.RETRY_WAIT)),
                eq(NotificationMessageStatus.FAILED), any(java.util.Date.class),
                eq("通知源已删除"));
        verify(sourceRepository).delete(source);
    }

    @Test
    void pagesSources() {
        NotificationSource source = new NotificationSource().setName("邮件告警")
                .setType(NotificationChannelType.WECOM).setEnabled(true)
                .setConfigCiphertext(configCodec.encode(Map.of(
                        "webhook_url", "https://example.com/hook")));
        source.setId(1);
        when(sourceRepository.findAll(any(org.springframework.data.jpa.domain.Specification.class),
                any(org.springframework.data.domain.Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(source)));

        NotificationSourceSearchDto search = new NotificationSourceSearchDto();
        search.setName("邮件");
        PageRowsVo<NotificationSourceVo> page = service.getPageList(search);

        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getRows()).hasSize(1);
    }

    private NotificationSourceDto emailDto(String name, String password) {
        NotificationSourceDto dto = new NotificationSourceDto();
        dto.setName(name);
        dto.setType(NotificationChannelType.EMAIL);
        dto.setConfig(new java.util.LinkedHashMap<>(Map.of(
                "smtp_host", "smtp.example.com",
                "smtp_port", 25,
                "username", "robot@example.com",
                "password", password,
                "from_address", "robot@example.com",
                "to_addresses", List.of("a@example.com"),
                "cc_addresses", List.of(),
                "security_mode", "STARTTLS")));
        dto.setEnabled(true);
        return dto;
    }

    private NotificationSource source(int id) {
        NotificationSource source = new NotificationSource();
        source.setId(id);
        return source;
    }
}
