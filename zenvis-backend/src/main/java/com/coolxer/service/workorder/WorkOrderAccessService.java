package com.coolxer.service.workorder;

import com.coolxer.commons.constant.SystemBuiltInConstants;
import com.coolxer.commons.constant.WorkOrderConstants;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.commons.enums.ResultCodeEnum;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.commons.exception.ApiException;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import com.coolxer.dao.mysql.repository.WorkOrderParticipantRepository;
import org.springframework.stereotype.Service;

import java.util.Objects;

/**
 * 工单菜单和工单数据访问边界。
 */
@Service
public class WorkOrderAccessService {

    private final UserRoleRepository userRoleRepository;
    private final RoleRepository roleRepository;
    private final MenuRepository menuRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final WorkOrderParticipantRepository participantRepository;

    public WorkOrderAccessService(UserRoleRepository userRoleRepository,
                                  RoleRepository roleRepository,
                                  MenuRepository menuRepository,
                                  RolePermissionRepository rolePermissionRepository,
                                  WorkOrderParticipantRepository participantRepository) {
        this.userRoleRepository = userRoleRepository;
        this.roleRepository = roleRepository;
        this.menuRepository = menuRepository;
        this.rolePermissionRepository = rolePermissionRepository;
        this.participantRepository = participantRepository;
    }

    public boolean canWorkbench(User user) {
        return hasMenu(user, WorkOrderConstants.MENU_WORKBENCH_PARAMS);
    }

    public boolean canManage(User user) {
        return hasMenu(user, WorkOrderConstants.MENU_MANAGE_PARAMS);
    }

    public boolean canTemplate(User user) {
        return hasMenu(user, WorkOrderConstants.MENU_TEMPLATE_PARAMS);
    }

    public void requireManage(User user) {
        if (!canManage(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public void requireTemplate(User user) {
        if (!canTemplate(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public void requireCreate(User user) {
        if (!canWorkbench(user) && !canManage(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public void requireUserOptions(User user) {
        if (!canWorkbench(user) && !canManage(user) && !canTemplate(user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public boolean isSuperAdmin(User user) {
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
        return SystemBuiltInConstants.isSuperAdmin(role);
    }

    public boolean canView(WorkOrder workOrder, User user) {
        if (workOrder == null || user == null) {
            return false;
        }
        if (isSuperAdmin(user)) {
            return true;
        }
        if (workOrder.getApplicantId() != null && workOrder.getApplicantId().equals(user.getId())) {
            return true;
        }
        return participantRepository.findByWorkOrderIdOrderByIdAsc(workOrder.getId()).stream()
                .filter(participant -> participant.getUserId().equals(user.getId()))
                .anyMatch(participant -> participant.getRole() != WorkOrderEnums.ParticipantRole.OBSERVER
                        || Boolean.TRUE.equals(participant.getActive()));
    }

    public void requireView(WorkOrder workOrder, User user) {
        if (!canView(workOrder, user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public boolean canCancel(WorkOrder workOrder, User user) {
        return canCancel(workOrder, user, isSuperAdmin(user));
    }

    public boolean canCancel(WorkOrder workOrder, User user, boolean superAdmin) {
        if (workOrder == null || user == null) {
            return false;
        }
        return superAdmin || Objects.equals(workOrder.getApplicantId(), user.getId());
    }

    public void requireCancel(WorkOrder workOrder, User user) {
        if (!canCancel(workOrder, user)) {
            throw new ApiException(ResultCodeEnum.NO_AUTHORITY);
        }
    }

    public boolean canComment(WorkOrder workOrder, User user) {
        return canView(workOrder, user);
    }

    private boolean hasMenu(User user, String params) {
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
        Menu menu = menuRepository.findFirstByTypeAndParams(MenuType.LOW_CODE_PAGE, params)
                .orElse(null);
        return menu != null && rolePermissionRepository.findByRoleIdAndPermissionId(
                userRole.getRoleId(), menu.getId()) != null;
    }
}
