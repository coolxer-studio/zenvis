package com.coolxer.service.workorder;

import com.coolxer.commons.constant.SystemBuiltInConstants;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.repository.UserRepository;
import com.coolxer.model.workorder.WorkOrderViews;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 工单用户目录，所有用户选择都必须经过这里校验。
 */
@Service
public class WorkOrderUserDirectory {

    private final UserRepository userRepository;

    public WorkOrderUserDirectory(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    public User require(Integer userId) {
        if (userId == null) {
            throw new ApiException(ResultCodeEnum.ERROR_USER_ID_MUST_NOT_NULL);
        }
        User user = userRepository.findById(userId);
        if (user == null) {
            throw new ApiException(ResultCodeEnum.ERROR_USER_IS_NOT_EXIST);
        }
        return user;
    }

    public User requireSelectable(Integer userId) {
        User user = require(userId);
        if (SystemBuiltInConstants.isSuperAdmin(user)) {
            throw new ApiException(ResultCodeEnum.NO_SUPPORTED.getCode(),
                    "工单办理人和观察人不能选择超级管理员");
        }
        return user;
    }

    public List<WorkOrderViews.UserOption> options(String keyword, Integer limit) {
        int size = limit == null ? 50 : Math.max(1, Math.min(limit, 200));
        String name = StringUtils.trimToNull(keyword);
        return userRepository.findByPageWithoutSuperAdmin(
                        PageRequest.of(0, size), name, null)
                .getContent()
                .stream()
                .map(this::option)
                .toList();
    }

    public WorkOrderViews.UserOption option(User user) {
        WorkOrderViews.UserOption option = new WorkOrderViews.UserOption();
        option.setId(user.getId());
        option.setName(user.getName());
        option.setEmail(user.getEmail());
        return option;
    }
}
