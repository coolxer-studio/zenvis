package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.system.dto.NotificationMessageSearchDto;
import com.coolxer.model.system.dto.NotificationSendDto;
import com.coolxer.model.system.dto.NotificationTestSendDto;
import com.coolxer.model.system.vo.NotificationMessageVo;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationServiceTest {

    private NotificationMessageRepository messageRepository;
    private NotificationSourceService sourceService;
    private NotificationChannelService channelService;
    private NotificationConfigCodec configCodec;
    private NotificationDispatchService dispatchService;
    private NotificationService service;

    @BeforeEach
    void setUp() {
        messageRepository = mock(NotificationMessageRepository.class);
        sourceService = mock(NotificationSourceService.class);
        channelService = mock(NotificationChannelService.class);
        configCodec = mock(NotificationConfigCodec.class);
        dispatchService = mock(NotificationDispatchService.class);
        service = new NotificationService(messageRepository, sourceService, channelService,
                mock(NotificationChannelConfig.class), configCodec,
                new NotificationLinkRenderer("https://zenvis.example.com"),
                dispatchService, 3);
    }

    @Test
    void createsPendingMessageForAsyncSend() {
        stubSource(true);
        when(configCodec.encodeVariables(any())).thenReturn("{}");
        when(messageRepository.save(any(NotificationMessage.class))).thenAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            message.setId(10);
            return message;
        });

        NotificationSendDto dto = new NotificationSendDto();
        dto.setSourceId(5);
        dto.setTitle("磁盘告警");
        dto.setContent("**使用率 95%**");
        dto.setSeverity(NotificationSeverity.WARNING);
        dto.setVariables(Map.of("id", "1"));

        NotificationMessageVo vo = service.send(dto);

        assertThat(vo.getId()).isEqualTo(10);
        assertThat(vo.getStatus()).isEqualTo(NotificationMessageStatus.PENDING);
        assertThat(vo.getTitle()).isEqualTo("磁盘告警");
        assertThat(vo.getMaxAttempts()).isEqualTo(3);
        verify(channelService).validate(eq(NotificationChannelType.WECOM), any());
    }

    @Test
    void rejectsDisabledSource() {
        stubSource(false);

        NotificationSendDto dto = new NotificationSendDto();
        dto.setSourceId(5);
        dto.setTitle("标题");
        dto.setContent("正文");

        assertThatThrownBy(() -> service.send(dto))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("已停用");
    }

    @Test
    void rejectsLinkAndTemplateTogetherBeforeSaving() {
        stubSource(true);

        NotificationSendDto dto = new NotificationSendDto();
        dto.setSourceId(5);
        dto.setTitle("标题");
        dto.setContent("正文");
        dto.setLink("https://example.com");
        dto.setLinkTemplate("/detail/{id}");
        dto.setVariables(Map.of("id", "1"));

        assertThatThrownBy(() -> service.send(dto))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("不能同时传入");
        verify(messageRepository, never()).save(any());
    }

    @Test
    void testSendUsesDefaultContentAndDoesNotRetry() {
        stubSource(true);
        when(configCodec.encodeVariables(any())).thenReturn("{}");
        when(messageRepository.save(any(NotificationMessage.class))).thenAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            message.setId(11);
            return message;
        });
        when(messageRepository.findById(11)).thenAnswer(invocation -> {
            NotificationMessage message = new NotificationMessage()
                    .setSourceName("企业微信告警")
                    .setChannelType(NotificationChannelType.WECOM)
                    .setTitle("通知渠道测试")
                    .setContent("这是一条来自 ZenVis 的通知渠道测试消息。")
                    .setStatus(NotificationMessageStatus.SUCCESS)
                    .setAttemptCount(1)
                    .setMaxAttempts(1)
                    .setIsTest(true);
            message.setId(11);
            return Optional.of(message);
        });

        NotificationMessageVo vo = service.test(5, new NotificationTestSendDto());

        assertThat(vo.getTitle()).isEqualTo("通知渠道测试");
        assertThat(vo.getIsTest()).isTrue();
        assertThat(vo.getMaxAttempts()).isEqualTo(1);
        verify(dispatchService).sendTest(11);
    }

    @Test
    void retriesFailedMessageAsNewRecord() {
        NotificationMessage original = new NotificationMessage()
                .setSourceId(5)
                .setSourceName("企业微信告警")
                .setChannelType(NotificationChannelType.WECOM)
                .setTitle("失败通知")
                .setContent("正文")
                .setSeverity(NotificationSeverity.ERROR)
                .setStatus(NotificationMessageStatus.FAILED)
                .setAttemptCount(3)
                .setMaxAttempts(3)
                .setIsTest(false)
                .setRequestVariables("{}");
        original.setId(20);
        when(messageRepository.findById(20)).thenReturn(Optional.of(original));
        stubSource(true);
        when(messageRepository.save(any(NotificationMessage.class))).thenAnswer(invocation -> {
            NotificationMessage message = invocation.getArgument(0);
            message.setId(21);
            return message;
        });

        NotificationMessageVo vo = service.retry(20);

        assertThat(vo.getId()).isEqualTo(21);
        assertThat(vo.getRetryOfId()).isEqualTo(20);
        assertThat(vo.getStatus()).isEqualTo(NotificationMessageStatus.PENDING);
        assertThat(vo.getAttemptCount()).isZero();
        assertThat(vo.getTitle()).isEqualTo("失败通知");
    }

    @Test
    void rejectsRetryForNonFailedMessage() {
        NotificationMessage message = new NotificationMessage()
                .setStatus(NotificationMessageStatus.SUCCESS);
        message.setId(20);
        when(messageRepository.findById(20)).thenReturn(Optional.of(message));

        assertThatThrownBy(() -> service.retry(20))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("只有发送失败");
    }

    @Test
    void pagesMessagesWithFilters() {
        NotificationMessage message = new NotificationMessage()
                .setSourceName("企业微信告警")
                .setChannelType(NotificationChannelType.WECOM)
                .setTitle("标题")
                .setContent("正文")
                .setStatus(NotificationMessageStatus.SUCCESS)
                .setSeverity(NotificationSeverity.INFO)
                .setAttemptCount(1)
                .setMaxAttempts(3)
                .setIsTest(false);
        message.setId(1);
        message.setCreateTime(new Date());
        when(messageRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(message)));

        NotificationMessageSearchDto search = new NotificationMessageSearchDto();
        search.setKeyword("标题");
        search.setStatus(NotificationMessageStatus.SUCCESS);
        search.setChannelType(NotificationChannelType.WECOM);
        search.setSourceId(5);
        search.setIsTest(false);
        PageRowsVo<NotificationMessageVo> page = service.getPageList(search);

        assertThat(page.getTotal()).isEqualTo(1);
        assertThat(page.getRows()).hasSize(1);
    }

    @Test
    void rejectsInvalidTimeFilter() {
        NotificationMessageSearchDto search = new NotificationMessageSearchDto();
        search.setStartTime("not-a-time");

        assertThatThrownBy(() -> service.getPageList(search))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("时间格式");
    }

    private void stubSource(boolean enabled) {
        NotificationSource source = new NotificationSource()
                .setName("企业微信告警")
                .setType(NotificationChannelType.WECOM)
                .setEnabled(enabled);
        source.setId(5);
        when(sourceService.requireSource(5)).thenReturn(source);
        when(sourceService.readConfig(source)).thenReturn(Map.of(
                "webhook_url", "https://example.com/hook"));
        when(sourceService.requireSource(anyInt())).thenReturn(source);
    }
}
