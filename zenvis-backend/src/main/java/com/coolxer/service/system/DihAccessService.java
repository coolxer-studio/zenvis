package com.coolxer.service.system;

import com.coolxer.commons.constant.DihAccessConstants;
import com.coolxer.commons.constant.SystemBuiltInConstants;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * DIH 功能权限判断。
 */
@Service
public class DihAccessService {

    @Autowired
    private UserRoleRepository userRoleRepository;

    @Autowired
    private RoleRepository roleRepository;

    @Autowired
    private MenuRepository menuRepository;

    @Autowired
    private RolePermissionRepository rolePermissionRepository;

    public boolean canUseDih(User user) {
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
        Menu permission = menuRepository.findFirstByTypeAndParams(
                MenuType.FUNCTION, DihAccessConstants.PERMISSION_PARAMS).orElse(null);
        if (permission == null) {
            return false;
        }
        return rolePermissionRepository.findByRoleIdAndPermissionId(
                userRole.getRoleId(), permission.getId()) != null;
    }

    public List<String> features(User user) {
        return canUseDih(user) ? List.of(DihAccessConstants.FEATURE) : List.of();
    }
}
