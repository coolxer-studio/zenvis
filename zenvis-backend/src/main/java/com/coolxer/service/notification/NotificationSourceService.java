package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.commons.enums.NotificationMessageStatus;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.NotificationSource;
import com.coolxer.dao.mysql.repository.NotificationMessageRepository;
import com.coolxer.dao.mysql.repository.NotificationSourceRepository;
import com.coolxer.model.base.vo.PageRowsVo;
import com.coolxer.model.system.dto.NotificationSourceDto;
import com.coolxer.model.system.dto.NotificationSourceSearchDto;
import com.coolxer.model.system.vo.NotificationSourceOptionVo;
import com.coolxer.model.system.vo.NotificationSourceVo;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

/**
 * 通知源管理。
 */
@Service
public class NotificationSourceService {

    private final NotificationSourceRepository sourceRepository;
    private final NotificationMessageRepository messageRepository;
    private final NotificationChannelConfig channelConfig;
    private final NotificationConfigCodec configCodec;
    private final NotificationChannelService channelService;
    private final NotificationLinkRenderer linkRenderer;
    private final NotificationTriggerUrlResolver triggerUrlResolver;

    public NotificationSourceService(NotificationSourceRepository sourceRepository,
                                     NotificationMessageRepository messageRepository,
                                     NotificationChannelConfig channelConfig,
                                     NotificationConfigCodec configCodec,
                                     NotificationChannelService channelService,
                                     NotificationLinkRenderer linkRenderer,
                                     NotificationTriggerUrlResolver triggerUrlResolver) {
        this.sourceRepository = sourceRepository;
        this.messageRepository = messageRepository;
        this.channelConfig = channelConfig;
        this.configCodec = configCodec;
        this.channelService = channelService;
        this.linkRenderer = linkRenderer;
        this.triggerUrlResolver = triggerUrlResolver;
    }

    @Transactional
    public NotificationSource create(NotificationSourceDto dto) {
        checkName(dto.getName(), null);
        Map<String, Object> config = channelConfig.normalize(dto.getType(), dto.getConfig());
        channelService.validate(dto.getType(), config);
        linkRenderer.validateTemplate(dto.getLinkTemplate());
        NotificationSource source = new NotificationSource()
                .setName(dto.getName().trim())
                .setType(dto.getType())
                .setConfigCiphertext(configCodec.encode(config))
                .setLinkTemplate(blankToNull(dto.getLinkTemplate()))
                .setEnabled(dto.getEnabled() == null || dto.getEnabled())
                .setRemark(blankToNull(dto.getRemark()));
        return sourceRepository.save(source);
    }

    @Transactional
    public boolean update(Integer id, NotificationSourceDto dto) {
        NotificationSource source = requireSource(id);
        checkName(dto.getName(), id);
        NotificationChannelType targetType = dto.getType() == null
                ? source.getType() : dto.getType();
        Map<String, Object> config;
        if (dto.getConfig() == null && targetType == source.getType()) {
            config = readConfig(source);
        } else {
            Map<String, Object> incoming = dto.getConfig() == null ? Map.of() : dto.getConfig();
            if (targetType == source.getType()) {
                incoming = channelConfig.mergeSecrets(targetType, incoming, readConfig(source));
            }
            config = channelConfig.normalize(targetType, incoming);
            channelService.validate(targetType, config);
        }
        linkRenderer.validateTemplate(dto.getLinkTemplate());
        boolean enabled = dto.getEnabled() == null
                ? Boolean.TRUE.equals(source.getEnabled()) : dto.getEnabled();
        source.setName(dto.getName().trim())
                .setType(targetType)
                .setConfigCiphertext(configCodec.encode(config))
                .setLinkTemplate(blankToNull(dto.getLinkTemplate()))
                .setEnabled(enabled)
                .setRemark(blankToNull(dto.getRemark()));
        sourceRepository.save(source);
        return true;
    }

    @Transactional
    public void delete(Integer id) {
        NotificationSource source = requireSource(id);
        messageRepository.failBySource(id,
                List.of(NotificationMessageStatus.PENDING, NotificationMessageStatus.RETRY_WAIT),
                NotificationMessageStatus.FAILED,
                new Date(),
                "通知源已删除");
        sourceRepository.delete(source);
    }

    public PageRowsVo<NotificationSourceVo> getPageList(NotificationSourceSearchDto searchDto) {
        NotificationSourceSearchDto search = searchDto == null
                ? new NotificationSourceSearchDto() : searchDto;
        int page = Math.max(search.getPage(), 1);
        int perPage = Math.max(search.getPerPage(), 1);
        Specification<NotificationSource> specification = (root, query, cb) -> {
            List<jakarta.persistence.criteria.Predicate> predicates = new ArrayList<>();
            if (StringUtils.hasText(search.getName())) {
                predicates.add(cb.like(root.get("name"), "%" + search.getName().trim() + "%"));
            }
            if (search.getType() != null) {
                predicates.add(cb.equal(root.get("type"), search.getType()));
            }
            if (search.getEnabled() != null) {
                predicates.add(cb.equal(root.get("enabled"), search.getEnabled()));
            }
            return cb.and(predicates.toArray(jakarta.persistence.criteria.Predicate[]::new));
        };
        Page<NotificationSource> result = sourceRepository.findAll(
                specification,
                PageRequest.of(page - 1, perPage,
                        Sort.by(Sort.Direction.DESC, "updateTime")));
        List<NotificationSourceVo> rows = result.getContent().stream()
                .map(this::toVo)
                .toList();
        return new PageRowsVo<>(rows, result.getTotalElements());
    }

    public NotificationSourceVo info(Integer id) {
        return toVo(requireSource(id));
    }

    public List<NotificationSourceOptionVo> options() {
        return sourceRepository.findByEnabledTrueOrderByNameAsc().stream()
                .map(source -> new NotificationSourceOptionVo(
                        source.getId(), source.getName(), source.getType()))
                .toList();
    }

    public NotificationSource requireSource(Integer id) {
        if (id == null) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知源不能为空");
        }
        return sourceRepository.findById(id).orElseThrow(() ->
                new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "通知源不存在"));
    }

    public Map<String, Object> readConfig(NotificationSource source) {
        return configCodec.decode(source.getConfigCiphertext());
    }

    public NotificationSourceVo toVo(NotificationSource source) {
        Map<String, Object> config = readConfig(source);
        NotificationSourceVo vo = NotificationSourceVo.from(source,
                channelConfig.mask(source.getType(), config));
        vo.setTriggerUrl(triggerUrlResolver.resolve(source.getLinkTemplate(), source.getId()));
        vo.setTriggerCurl(triggerUrlResolver.buildCurl(source.getLinkTemplate(), source.getId()));
        return vo;
    }

    private void checkName(String name, Integer excludeId) {
        if (!StringUtils.hasText(name)) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "通知源名称不能为空");
        }
        String trimmed = name.trim();
        boolean exists = excludeId == null
                ? sourceRepository.findByName(trimmed).isPresent()
                : sourceRepository.findByNameAndIdNot(trimmed, excludeId).isPresent();
        if (exists) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "通知源名称已存在");
        }
    }

    private String blankToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }
}
