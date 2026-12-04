package com.coolxer.service.notification;

import com.coolxer.commons.constant.NotificationConstants;
import com.coolxer.commons.constant.SystemBuiltInConstants;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import org.springframework.stereotype.Service;

/**
 * 通知管理菜单权限校验。
 */
@Service
public class NotificationAccessService {

    private final UserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final MenuRepository menuRepository;
    private final RolePermissionRepository rolePermissionRepository;

    public NotificationAccessService(UserRoleRepository userRoleRepository,
                                     RoleRepository roleRepository,
                                     MenuRepository menuRepository,
                                     RolePermissionRepository rolePermissionRepository) {
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.menuRepository = menuRepository;
        this.rolePermissionRepository = rolePermissionRepository;
    }

    public void requireManage(User user) {
        if (!canManage(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public boolean canManage(User user) {
        if (user == null) {
            return false;
        }
        if (SystemBuiltInConstants.isSuperAdmin(user)) {
            return true;
        }
        UserRole userRole = userRoleRepository.findByUserId(user.getId());
        if (userRole == null) {
            return false;
        }
        Role role = roleRepository.findById(userRole.getRoleId());
        if (SystemBuiltInConstants.isSuperAdmin(role)) {
            return true;
        }
        Menu menu = menuRepository.findFirstByTypeAndParams(
                MenuType.LOW_CODE_PAGE, NotificationConstants.MENU_PARAMS).orElse(null);
        return menu != null && rolePermissionRepository.findByRoleIdAndPermissionId(
                userRole.getRoleId(), menu.getId()) != null;
    }
}
