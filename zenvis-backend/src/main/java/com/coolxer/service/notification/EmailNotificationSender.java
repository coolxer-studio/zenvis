package com.coolxer.service.notification;

import com.coolxer.commons.enums.NotificationChannelType;
import com.coolxer.dao.mysql.entity.NotificationMessage;
import com.coolxer.dao.mysql.entity.NotificationSource;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.util.HtmlUtils;

import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * SMTP 邮件通知。
 */
@Component
public class EmailNotificationSender implements NotificationChannelSender {

    private final NotificationChannelConfig channelConfig;
    private final NotificationMarkdownRenderer markdownRenderer;

    public EmailNotificationSender(NotificationChannelConfig channelConfig,
                                   NotificationMarkdownRenderer markdownRenderer) {
        this.channelConfig = channelConfig;
        this.markdownRenderer = markdownRenderer;
    }

    @Override
    public NotificationChannelType type() {
        return NotificationChannelType.EMAIL;
    }

    @Override
    public void validate(Map<String, Object> config) {
        channelConfig.validate(type(), config);
    }

    @Override
    public void send(NotificationSource source, Map<String, Object> config, NotificationMessage message) {
        try {
            JavaMailSenderImpl sender = buildSender(config);
            MimeMessage mimeMessage = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    mimeMessage, true, StandardCharsets.UTF_8.name());
            helper.setSubject(message.getTitle());
            String fromAddress = channelConfig.textValue(config, "from_address");
            String fromName = channelConfig.textValue(config, "from_name");
            if (StringUtils.hasText(fromName)) {
                helper.setFrom(fromAddress, fromName);
            } else {
                helper.setFrom(fromAddress);
            }
            List<String> to = channelConfig.stringList(config.get("to_addresses"));
            helper.setTo(to.toArray(String[]::new));
            List<String> cc = channelConfig.stringList(config.get("cc_addresses"));
            if (!cc.isEmpty()) {
                helper.setCc(cc.toArray(String[]::new));
            }
            String html = buildHtml(message);
            String plainText = markdownRenderer.toPlainText(message.getContent());
            if (StringUtils.hasText(message.getLink())) {
                plainText += "\n\n查看详情：" + message.getLink();
            }
            helper.setText(plainText, html);
            sender.send(mimeMessage);
        } catch (Exception e) {
            throw new NotificationDeliveryException("邮件发送失败：" + e.getMessage(), e);
        }
    }

    private JavaMailSenderImpl buildSender(Map<String, Object> config) {
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(channelConfig.textValue(config, "smtp_host"));
        sender.setPort(Integer.parseInt(String.valueOf(config.get("smtp_port"))));
        sender.setDefaultEncoding(StandardCharsets.UTF_8.name());
        String username = channelConfig.textValue(config, "username");
        String password = channelConfig.textValue(config, "password");
        if (StringUtils.hasText(username)) {
            sender.setUsername(username);
        }
        if (StringUtils.hasText(password)) {
            sender.setPassword(password);
        }
        String securityMode = channelConfig.textValue(config, "security_mode");
        Properties properties = new Properties();
        properties.setProperty("mail.smtp.auth", String.valueOf(StringUtils.hasText(username)));
        properties.setProperty("mail.smtp.connectiontimeout", "10000");
        properties.setProperty("mail.smtp.timeout", "10000");
        properties.setProperty("mail.smtp.writetimeout", "10000");
        if ("SSL".equalsIgnoreCase(securityMode)) {
            properties.setProperty("mail.smtp.ssl.enable", "true");
        } else if ("STARTTLS".equalsIgnoreCase(securityMode)) {
            properties.setProperty("mail.smtp.starttls.enable", "true");
            properties.setProperty("mail.smtp.starttls.required", "true");
        }
        sender.setJavaMailProperties(properties);
        return sender;
    }

    private String buildHtml(NotificationMessage message) {
        StringBuilder html = new StringBuilder();
        html.append("<div style=\"font-family:Arial,'Microsoft YaHei',sans-serif;line-height:1.7;color:#1f2937;\">");
        html.append("<h2 style=\"font-size:20px;margin:0 0 16px;\">")
                .append(HtmlUtils.htmlEscape(message.getTitle()))
                .append("</h2>");
        html.append(markdownRenderer.toHtml(message.getContent()));
        if (StringUtils.hasText(message.getLink())) {
            html.append("<p style=\"margin-top:20px;\"><a href=\"")
                    .append(HtmlUtils.htmlEscape(message.getLink()))
                    .append("\" style=\"display:inline-block;padding:8px 16px;background:#2563eb;color:#fff;text-decoration:none;border-radius:6px;\">查看详情</a></p>");
        }
        html.append("</div>");
        return html.toString();
    }
}
