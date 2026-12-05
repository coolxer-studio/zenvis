package com.coolxer.service.workorder;

import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderAction;
import com.coolxer.dao.mysql.entity.WorkOrderAttachment;
import com.coolxer.dao.mysql.repository.WorkOrderActionRepository;
import com.coolxer.dao.mysql.repository.WorkOrderAttachmentRepository;
import com.coolxer.model.workorder.WorkOrderViews;
import com.coolxer.service.core.MinioService;
import com.coolxer.utils.StorageObjectKey;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

/**
 * 工单附件上传、下载和删除。
 */
@Service
public class WorkOrderAttachmentService {

    private final WorkOrderService workOrderService;
    private final WorkOrderAccessService accessService;
    private final WorkOrderAttachmentRepository attachmentRepository;
    private final WorkOrderActionRepository actionRepository;
    private final MinioService minioService;

    @Value("${app.work-order.attachment.bucket:}")
    private String bucket;

    @Value("${app.work-order.attachment.max-size:20971520}")
    private long maxSize;

    @Value("${app.work-order.attachment.max-count:20}")
    private int maxCount;

    @Value("${app.work-order.attachment.allowed-extensions:png,jpg,jpeg,gif,webp,pdf,txt,csv,log,json,xlsx,xls,docx,doc,zip}")
    private String allowedExtensions;

    public WorkOrderAttachmentService(WorkOrderService workOrderService,
                                      WorkOrderAccessService accessService,
                                      WorkOrderAttachmentRepository attachmentRepository,
                                      WorkOrderActionRepository actionRepository,
                                      MinioService minioService) {
        this.workOrderService = workOrderService;
        this.accessService = accessService;
        this.attachmentRepository = attachmentRepository;
        this.actionRepository = actionRepository;
        this.minioService = minioService;
    }

    @Transactional
    public WorkOrderAttachment upload(User user,
                                      Integer ticketId,
                                      Integer actionId,
                                      MultipartFile file) {
        WorkOrder ticket = workOrderService.requireTicket(ticketId);
        accessService.requireView(ticket, user);
        if (ticket.getStatus() == WorkOrderEnums.Status.DRAFT) {
            if (!ticket.getApplicantId().equals(user.getId())) {
                throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
            }
        } else if (isTerminal(ticket.getStatus())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "已结束工单不能上传附件");
        } else if (!accessService.canComment(ticket, user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        ValidatedFile validatedFile = validateFile(file);
        int countLimit = maxCount > 0 ? maxCount : WorkOrderConstants.MAX_ATTACHMENTS;
        long count = attachmentRepository.countByWorkOrderIdAndIsDelete(ticketId, 0);
        if (count >= countLimit) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "单个工单附件数量已达上限");
        }
        return store(user, file, ticketId, actionId,
                "work-order/" + ticket.getCode(), validatedFile);
    }

    @Transactional
    public WorkOrderAttachment uploadTemporary(User user, MultipartFile file) {
        accessService.requireCreate(user);
        ValidatedFile validatedFile = validateFile(file);
        return store(user, file, WorkOrderConstants.TEMP_ATTACHMENT_WORK_ORDER_ID, null,
                "work-order/temp/" + user.getId(), validatedFile);
    }

    private ValidatedFile validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(ResultCodeEnum.FIELD_IS_EMPTY.getCode(), "请选择附件");
        }
        long size = maxSize > 0 ? maxSize : WorkOrderConstants.MAX_ATTACHMENT_SIZE;
        if (file.getSize() > size) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "附件不能超过 " + (size / 1024 / 1024) + "MB");
        }
        String fileName = StorageObjectKey.sanitizeFileName(file.getOriginalFilename());
        String extension = extension(fileName);
        if (!allowed().contains(extension)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "不支持的附件类型：" + extension);
        }
        return new ValidatedFile(fileName,
                StringUtils.defaultIfBlank(file.getContentType(), "application/octet-stream"),
                file.getSize());
    }

    private WorkOrderAttachment store(User user,
                                      MultipartFile source,
                                      Integer ticketId,
                                      Integer actionId,
                                      String objectPrefix,
                                      ValidatedFile file) {
        String objectName = objectPrefix + "/"
                + UUID.randomUUID().toString().replace("-", "") + "-" + file.fileName();
        try (InputStream inputStream = source.getInputStream()) {
            minioService.uploadStream(objectName, inputStream, file.size(),
                    file.contentType(), StringUtils.trimToNull(bucket));
        } catch (Exception e) {
            throw new ApiException(ResultCodeEnum.FILE_WRITE_FAIL.getCode(), "附件上传失败");
        }
        WorkOrderAttachment attachment = new WorkOrderAttachment()
                .setWorkOrderId(ticketId)
                .setActionId(actionId)
                .setFileName(file.fileName())
                .setObjectName(objectName)
                .setBucket(StringUtils.trimToNull(bucket))
                .setContentType(file.contentType())
                .setFileSize(file.size())
                .setUploaderId(user.getId())
                .setUploaderName(user.getName());
        try {
            attachment = attachmentRepository.saveAndFlush(attachment);
        } catch (RuntimeException e) {
            try {
                minioService.deleteFile(objectName, StringUtils.trimToNull(bucket));
            } catch (RuntimeException ignored) {
                // best effort
            }
            throw e;
        }
        return attachment;
    }

    public Download download(User user, Integer ticketId, Integer attachmentId) {
        WorkOrder ticket = workOrderService.requireTicket(ticketId);
        accessService.requireView(ticket, user);
        WorkOrderAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "附件不存在"));
        if (!Objects.equals(attachment.getWorkOrderId(), ticketId)
                || Integer.valueOf(1).equals(attachment.getIsDelete())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "附件不存在");
        }
        InputStream stream = minioService.downloadFile(
                attachment.getObjectName(),
                StringUtils.defaultIfBlank(attachment.getBucket(), bucket));
        return new Download(stream, attachment.getFileName(),
                attachment.getContentType(), attachment.getFileSize());
    }

    public WorkOrderViews.AttachmentView toView(WorkOrderAttachment attachment) {
        WorkOrderViews.AttachmentView view = new WorkOrderViews.AttachmentView();
        view.setId(attachment.getId());
        view.setAttachmentId(attachment.getId());
        view.setActionId(attachment.getActionId());
        view.setFileName(attachment.getFileName());
        view.setContentType(attachment.getContentType());
        view.setFileSize(attachment.getFileSize());
        view.setUploaderId(attachment.getUploaderId());
        view.setUploaderName(attachment.getUploaderName());
        view.setCreateTime(attachment.getCreateTime());
        if (attachment.getWorkOrderId() != null
                && attachment.getWorkOrderId() > WorkOrderConstants.TEMP_ATTACHMENT_WORK_ORDER_ID) {
            view.setDownloadUrl("/zenvis/api/v1/work-order/" + attachment.getWorkOrderId()
                    + "/attachment/" + attachment.getId() + "/download");
        }
        return view;
    }

    @Transactional
    public void delete(User user, Integer ticketId, Integer attachmentId) {
        WorkOrder ticket = workOrderService.requireTicket(ticketId);
        accessService.requireView(ticket, user);
        WorkOrderAttachment attachment = attachmentRepository.findById(attachmentId)
                .orElseThrow(() -> new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                        "附件不存在"));
        if (!Objects.equals(attachment.getWorkOrderId(), ticketId)
                || Integer.valueOf(1).equals(attachment.getIsDelete())) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(), "附件不存在");
        }
        if (!attachment.getUploaderId().equals(user.getId()) && !accessService.canManage(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
        attachment.setIsDelete(1);
        attachmentRepository.save(attachment);
        try {
            minioService.deleteFile(attachment.getObjectName(),
                    StringUtils.defaultIfBlank(attachment.getBucket(), bucket));
        } catch (RuntimeException ignored) {
            // 元数据删除优先，对象清理失败不阻塞
        }
        actionRepository.save(new WorkOrderAction()
                .setWorkOrderId(ticketId)
                .setTaskId(attachment.getActionId())
                .setActionType(WorkOrderEnums.ActionType.ATTACHMENT_DELETE)
                .setFromStatus(ticket.getStatus())
                .setToStatus(ticket.getStatus())
                .setOperatorId(user.getId())
                .setOperatorName(user.getName())
                .setOperatorEmail(user.getEmail())
                .setComment("删除附件：" + attachment.getFileName()));
    }

    private List<String> allowed() {
        return Arrays.stream(StringUtils.defaultIfBlank(allowedExtensions,
                        String.join(",", WorkOrderConstants.DEFAULT_ATTACHMENT_EXTENSIONS))
                        .split(","))
                .map(value -> value.trim().toLowerCase(Locale.ROOT))
                .filter(StringUtils::isNotBlank)
                .toList();
    }

    private String extension(String fileName) {
        int dot = fileName == null ? -1 : fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private boolean isTerminal(WorkOrderEnums.Status status) {
        return status == WorkOrderEnums.Status.COMPLETED
                || status == WorkOrderEnums.Status.REJECTED
                || status == WorkOrderEnums.Status.CANCELLED;
    }

    public record Download(InputStream stream, String fileName,
                           String contentType, long size) {
    }

    private record ValidatedFile(String fileName, String contentType, long size) {
    }
}
