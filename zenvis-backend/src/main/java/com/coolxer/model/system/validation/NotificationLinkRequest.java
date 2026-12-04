package com.coolxer.model.system.validation;

import java.util.Map;

/**
 * 可携带通知链接或链接模板的请求。
 */
public interface NotificationLinkRequest {

    String getLink();

    String getLinkTemplate();

    Map<String, String> getVariables();
}
