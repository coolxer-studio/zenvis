package com.coolxer.service.system;

import com.coolxer.commons.constant.DihAccessConstants;
import com.coolxer.commons.enums.MenuType;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.RolePermission;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DihAccessServiceTest {

    @Mock
    private UserRoleRepository userRoleRepository;

    @Mock
    private RoleRepository roleRepository;

    @Mock
    private MenuRepository menuRepository;

    @Mock
    private RolePermissionRepository rolePermissionRepository;

    private DihAccessService service;

    @BeforeEach
    void setUp() {
        service = new DihAccessService();
        ReflectionTestUtils.setField(service, "userRoleRepository", userRoleRepository);
        ReflectionTestUtils.setField(service, "roleRepository", roleRepository);
        ReflectionTestUtils.setField(service, "menuRepository", menuRepository);
        ReflectionTestUtils.setField(service, "rolePermissionRepository", rolePermissionRepository);
    }

    @Test
    void nullUserHasNoAccess() {
        assertThat(service.canUseDih(null)).isFalse();
        assertThat(service.features(null)).isEmpty();
    }

    @Test
    void superAdminUserAlwaysHasAccess() {
        User user = user(7);
        user.setIsSuperAdmin(true);

        assertThat(service.canUseDih(user)).isTrue();
        assertThat(service.features(user)).containsExactly(DihAccessConstants.FEATURE);
    }

    @Test
    void superAdminRoleAlwaysHasAccess() {
        User user = user(7);
        when(userRoleRepository.findByUserId(7)).thenReturn(userRole(5));
        when(roleRepository.findById(5)).thenReturn(role(5, true));

        assertThat(service.canUseDih(user)).isTrue();
    }

    @Test
    void roleWithDihPermissionHasAccess() {
        User user = user(7);
        Menu permission = permission(42);
        when(userRoleRepository.findByUserId(7)).thenReturn(userRole(5));
        when(roleRepository.findById(5)).thenReturn(role(5, false));
        when(menuRepository.findFirstByTypeAndParams(
                MenuType.FUNCTION, DihAccessConstants.PERMISSION_PARAMS))
                .thenReturn(Optional.of(permission));
        when(rolePermissionRepository.findByRoleIdAndPermissionId(5, 42))
                .thenReturn(new RolePermission(5, 42));

        assertThat(service.canUseDih(user)).isTrue();
        assertThat(service.features(user)).containsExactly(DihAccessConstants.FEATURE);
    }

    @Test
    void roleWithoutDihPermissionHasNoAccess() {
        User user = user(7);
        when(userRoleRepository.findByUserId(7)).thenReturn(userRole(5));
        when(roleRepository.findById(5)).thenReturn(role(5, false));
        when(menuRepository.findFirstByTypeAndParams(
                MenuType.FUNCTION, DihAccessConstants.PERMISSION_PARAMS))
                .thenReturn(Optional.of(permission(42)));
        when(rolePermissionRepository.findByRoleIdAndPermissionId(5, 42)).thenReturn(null);

        assertThat(service.canUseDih(user)).isFalse();
    }

    @Test
    void missingPermissionNodeHasNoAccess() {
        User user = user(7);
        when(userRoleRepository.findByUserId(7)).thenReturn(userRole(5));
        when(roleRepository.findById(5)).thenReturn(role(5, false));
        when(menuRepository.findFirstByTypeAndParams(
                MenuType.FUNCTION, DihAccessConstants.PERMISSION_PARAMS))
                .thenReturn(Optional.empty());

        assertThat(service.canUseDih(user)).isFalse();
    }

    private static User user(int id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    private static UserRole userRole(int roleId) {
        return new UserRole().setRoleId(roleId);
    }

    private static Role role(int id, boolean superAdmin) {
        Role role = new Role();
        role.setId(id);
        role.setIsSuperAdmin(superAdmin);
        return role;
    }

    private static Menu permission(int id) {
        Menu menu = new Menu()
                .setName(DihAccessConstants.PERMISSION_NAME)
                .setType(MenuType.FUNCTION)
                .setParams(DihAccessConstants.PERMISSION_PARAMS);
        menu.setId(id);
        return menu;
    }
}
