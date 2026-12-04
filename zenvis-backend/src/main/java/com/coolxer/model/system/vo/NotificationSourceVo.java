package com.coolxer.model.system.vo;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.dao.mysql.entity.NotificationSource;
import lombok.Data;

import java.util.Date;
import java.util.Map;

/**
 * 通知源展示对象。
 */
@Data
public class NotificationSourceVo {

    private Integer id;
    private String name;
    private NotificationChannelType type;
    private String typeDescription;
    private Map<String, Object> config;
    private String linkTemplate;
    private String triggerUrl;
    private String triggerCurl;
    private Boolean enabled;
    private String remark;
    private Date createTime;
    private Date updateTime;

    public static NotificationSourceVo from(NotificationSource source, Map<String, Object> maskedConfig) {
        NotificationSourceVo vo = new NotificationSourceVo();
        vo.setId(source.getId());
        vo.setName(source.getName());
        vo.setType(source.getType());
        vo.setTypeDescription(source.getType() == null ? "" : source.getType().getDescription());
        vo.setConfig(maskedConfig);
        vo.setLinkTemplate(source.getLinkTemplate());
        vo.setEnabled(Boolean.TRUE.equals(source.getEnabled()));
        vo.setRemark(source.getRemark());
        vo.setCreateTime(source.getCreateTime());
        vo.setUpdateTime(source.getUpdateTime());
        return vo;
    }
}
