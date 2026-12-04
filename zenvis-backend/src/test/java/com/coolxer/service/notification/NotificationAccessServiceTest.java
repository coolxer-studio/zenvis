package com.coolxer.service.notification;

import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.commons.exception.ApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotificationAccessServiceTest {

    private UserRoleRepository userRoleRepository;
    private RoleRepository roleRepository;
    private MenuRepository menuRepository;
    private RolePermissionRepository rolePermissionRepository;
    private NotificationAccessService service;

    @BeforeEach
    void setUp() {
        userRoleRepository = mock(UserRoleRepository.class);
        roleRepository = mock(RoleRepository.class);
        menuRepository = mock(MenuRepository.class);
        rolePermissionRepository = mock(RolePermissionRepository.class);
        service = new NotificationAccessService(userRoleRepository, roleRepository,
                menuRepository, rolePermissionRepository);
    }

    @Test
    void allowsSuperAdmin() {
        User user = new User();
        user.setId(1);
        user.setIsSuperAdmin(true);

        assertThat(service.canManage(user)).isTrue();
    }

    @Test
    void rejectsUserWithoutRole() {
        User user = new User();
        user.setId(2);
        when(userRoleRepository.findByUserId(2)).thenReturn(null);

        assertThat(service.canManage(user)).isFalse();
        assertThatThrownBy(() -> service.requireManage(user))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("没有权限");
    }

    @Test
    void allowsRoleWithNotificationPermission() {
        User user = new User();
        user.setId(3);
        UserRole userRole = new UserRole();
        userRole.setUserId(3);
        userRole.setRoleId(8);
        Role role = new Role();
        role.setId(8);
        Menu menu = new Menu();
        menu.setId(88);
        when(userRoleRepository.findByUserId(3)).thenReturn(userRole);
        when(roleRepository.findById(8)).thenReturn(role);
        when(menuRepository.findFirstByTypeAndParams(MenuType.LOW_CODE_PAGE, "notification"))
                .thenReturn(Optional.of(menu));
        when(rolePermissionRepository.findByRoleIdAndPermissionId(8, 88))
                .thenReturn(new com.coolxer.dao.mysql.entity.RolePermission(8, 88));

        assertThat(service.canManage(user)).isTrue();
    }

    @Test
    void rejectsRoleWithoutNotificationPermission() {
        User user = new User();
        user.setId(3);
        UserRole userRole = new UserRole();
        userRole.setUserId(3);
        userRole.setRoleId(8);
        Role role = new Role();
        role.setId(8);
        Menu menu = new Menu();
        menu.setId(88);
        when(userRoleRepository.findByUserId(3)).thenReturn(userRole);
        when(roleRepository.findById(8)).thenReturn(role);
        when(menuRepository.findFirstByTypeAndParams(MenuType.LOW_CODE_PAGE, "notification"))
                .thenReturn(Optional.of(menu));
        when(rolePermissionRepository.findByRoleIdAndPermissionId(8, 88)).thenReturn(null);

        assertThat(service.canManage(user)).isFalse();
    }
}
