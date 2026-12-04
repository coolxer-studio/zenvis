package com.coolxer.commons.constant;

/**
 * 通知模块常量。
 */
public final class NotificationConstants {

    private NotificationConstants() {
    }

    public static final String MENU_NAME = "通知管理";
    public static final String MENU_PARAMS = "notification";
    public static final String CONTENT_FORMAT_MARKDOWN = "MARKDOWN";
    public static final String DEFAULT_TRIGGER_TEMPLATE =
            "/zenvis/api/v1/system/notification/message/send"
                    + "?source_id={source_id}&title={title}&content={content}&severity={severity}";
    public static final int DEFAULT_MAX_ATTEMPTS = 3;
    public static final int MAX_TITLE_LENGTH = 200;
    public static final int MAX_LINK_LENGTH = 2048;
    public static final int MAX_ERROR_LENGTH = 4000;
}
