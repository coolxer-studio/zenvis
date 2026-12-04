package com.coolxer.service.notification;

import com.coolxer.commons.constant.NotificationConstants;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.enums.NotificationSeverity;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.system.dto.NotificationMessageSearchDto;
import com.coolxer.model.system.dto.NotificationSendDto;
import com.coolxer.model.system.dto.NotificationTestSendDto;
import com.coolxer.model.system.vo.NotificationMessageVo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 通知发送与消息记录服务。
 */
@Service
public class NotificationService {

    private final NotificationMessageRepository messageRepository;
    private final NotificationSourceService sourceService;
    private final NotificationChannelService channelService;
    private final NotificationChannelConfig channelConfig;
    private final NotificationConfigCodec configCodec;
    private final NotificationLinkRenderer linkRenderer;
    private final NotificationDispatchService dispatchService;
    private final int maxAttempts;

    public NotificationService(NotificationMessageRepository messageRepository,
                               NotificationSourceService sourceService,
                               NotificationChannelService channelService,
                               NotificationChannelConfig channelConfig,
                               NotificationConfigCodec configCodec,
                               NotificationLinkRenderer linkRenderer,
                               NotificationDispatchService dispatchService,
                               @Value("${app.notification.max-attempts:3}") int maxAttempts) {
        this.messageRepository = messageRepository;
        this.sourceService = sourceService;
        this.channelService = channelService;
        this.channelConfig = channelConfig;
        this.configCodec = configCodec;
        this.linkRenderer = linkRenderer;
        this.dispatchService = dispatchService;
        this.maxAttempts = Math.max(maxAttempts, 1);
    }

    @Transactional
    public NotificationMessageVo send(NotificationSendDto dto) {
        NotificationSource source = sourceService.requireSource(dto.getSourceId());
        if (!Boolean.TRUE.equals(source.getEnabled())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知源已停用");
        }
        Map<String, Object> config = sourceService.readConfig(source);
        channelService.validate(source.getType(), config);
        NotificationMessage message = createMessage(source, config, dto.getTitle(), dto.getContent(),
                dto.getSeverity(), dto.getVariables(), dto.getLink(), dto.getLinkTemplate(), false, null);
        message.setMaxAttempts(maxAttempts);
        return NotificationMessageVo.from(messageRepository.save(message));
    }

    @Transactional
    public NotificationMessageVo test(Integer sourceId, NotificationTestSendDto dto) {
        NotificationSource source = sourceService.requireSource(sourceId);
        Map<String, Object> config = sourceService.readConfig(source);
        channelService.validate(source.getType(), config);
        NotificationTestSendDto testDto = dto == null ? new NotificationTestSendDto() : dto;
        String title = StringUtils.hasText(testDto.getTitle())
                ? testDto.getTitle() : "通知渠道测试";
        String content = StringUtils.hasText(testDto.getContent())
                ? testDto.getContent() : "这是一条来自 ZenVis 的通知渠道测试消息。";
        NotificationMessage message = createMessage(source, config, title, content,
                testDto.getSeverity(), testDto.getVariables(), testDto.getLink(),
                testDto.getLinkTemplate(), true, null);
        message.setMaxAttempts(1);
        message = messageRepository.save(message);
        dispatchService.sendTest(message.getId());
        return NotificationMessageVo.from(messageRepository.findById(message.getId())
                .orElse(message));
    }

    @Transactional
    public NotificationMessageVo retry(Integer messageId) {
        NotificationMessage original = requireMessage(messageId);
        if (original.getStatus() != NotificationMessageStatus.FAILED) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "只有发送失败的消息可以重发");
        }
        NotificationSource source = sourceService.requireSource(original.getSourceId());
        if (!Boolean.TRUE.equals(source.getEnabled())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知源已停用");
        }
        Map<String, Object> config = sourceService.readConfig(source);
        channelService.validate(source.getType(), config);
        NotificationMessage message = new NotificationMessage()
                .setSourceId(source.getId())
                .setSourceName(source.getName())
                .setChannelType(source.getType())
                .setTargetSummary(channelConfig.targetSummary(source.getType(), config))
                .setTitle(original.getTitle())
                .setContent(original.getContent())
                .setContentFormat(NotificationConstants.CONTENT_FORMAT_MARKDOWN)
                .setSeverity(original.getSeverity())
                .setLink(original.getLink())
                .setRequestVariables(original.getRequestVariables())
                .setStatus(NotificationMessageStatus.PENDING)
                .setAttemptCount(0)
                .setMaxAttempts(maxAttempts)
                .setNextRetryAt(new Date())
                .setIsTest(Boolean.TRUE.equals(original.getIsTest()))
                .setRetryOfId(original.getId());
        return NotificationMessageVo.from(messageRepository.save(message));
    }

    public PageRowsVo<NotificationMessageVo> getPageList(NotificationMessageSearchDto searchDto) {
        NotificationMessageSearchDto search = searchDto == null
                ? new NotificationMessageSearchDto() : searchDto;
        Date start = parseTime(search.getStartTime());
        Date end = parseTime(search.getEndTime());
        int page = Math.max(search.getPage(), 1);
        int perPage = Math.max(search.getPerPage(), 1);
        Specification<NotificationMessage> specification = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            if (StringUtils.hasText(search.getKeyword())) {
                String keyword = "%" + search.getKeyword().trim() + "%";
                predicates.add(cb.or(
                        cb.like(root.get("title"), keyword),
                        cb.like(root.get("sourceName"), keyword),
                        cb.like(root.get("targetSummary"), keyword)));
            }
            if (search.getStatus() != null) {
                predicates.add(cb.equal(root.get("status"), search.getStatus()));
            }
            if (search.getChannelType() != null) {
                predicates.add(cb.equal(root.get("channelType"), search.getChannelType()));
            }
            if (search.getSourceId() != null) {
                predicates.add(cb.equal(root.get("sourceId"), search.getSourceId()));
            }
            if (search.getIsTest() != null) {
                predicates.add(cb.equal(root.get("isTest"), search.getIsTest()));
            }
            if (start != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createTime"), start));
            }
            if (end != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createTime"), end));
            }
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        Page<NotificationMessage> result = messageRepository.findAll(
                specification,
                PageRequest.of(page - 1, perPage,
                        Sort.by(Sort.Direction.DESC, "createTime")));
        return new PageRowsVo<>(result.getContent().stream()
                .map(NotificationMessageVo::from).toList(), result.getTotalElements());
    }

    public NotificationMessageVo info(Integer id) {
        return NotificationMessageVo.from(requireMessage(id));
    }

    private NotificationMessage createMessage(NotificationSource source,
                                              Map<String, Object> config,
                                              String title,
                                              String content,
                                              NotificationSeverity severity,
                                              Map<String, String> variables,
                                              String link,
                                              String linkTemplate,
                                              boolean test,
                                              Integer retryOfId) {
        if (!StringUtils.hasText(title)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知标题不能为空");
        }
        if (!StringUtils.hasText(content)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知正文不能为空");
        }
        LinkRequest request = new LinkRequest(variables, link, linkTemplate);
        String renderedLink = linkRenderer.render(request, null);
        return new NotificationMessage()
                .setSourceId(source.getId())
                .setSourceName(source.getName())
                .setChannelType(source.getType())
                .setTargetSummary(channelConfig.targetSummary(source.getType(), config))
                .setTitle(title.trim())
                .setContent(content)
                .setContentFormat(NotificationConstants.CONTENT_FORMAT_MARKDOWN)
                .setSeverity(severity == null ? NotificationSeverity.INFO : severity)
                .setLink(renderedLink)
                .setRequestVariables(configCodec.encodeVariables(variables))
                .setStatus(NotificationMessageStatus.PENDING)
                .setAttemptCount(0)
                .setMaxAttempts(maxAttempts)
                .setNextRetryAt(new Date())
                .setIsTest(test)
                .setRetryOfId(retryOfId);
    }

    private NotificationMessage requireMessage(Integer id) {
        if (id == null) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知消息不能为空");
        }
        return messageRepository.findById(id).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知消息不存在"));
    }

    private Date parseTime(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String text = value.trim();
        String[] patterns = {"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd"};
        for (String pattern : patterns) {
            try {
                SimpleDateFormat format = new SimpleDateFormat(pattern);
                format.setLenient(false);
                return format.parse(text);
            } catch (ParseException ignored) {
            }
        }
        throw new ApiException(ResultCodeEnum.INVALID_TIME.getCode(), "时间格式不正确");
    }

    private record LinkRequest(Map<String, String> variables,
                               String link,
                               String linkTemplate) implements
            com.coolxer.model.system.validation.NotificationLinkRequest {

        @Override
        public String getLink() {
            return link;
        }

        @Override
        public String getLinkTemplate() {
            return linkTemplate;
        }

        @Override
        public Map<String, String> getVariables() {
            return variables;
        }
    }
}
