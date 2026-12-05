package com.coolxer.service.workorder;

import com.coolxer.commons.enums.MenuType;
import com.coolxer.commons.enums.WorkOrderEnums;
import com.coolxer.dao.mysql.entity.Menu;
import com.coolxer.dao.mysql.entity.Role;
import com.coolxer.dao.mysql.entity.RolePermission;
import com.coolxer.dao.mysql.entity.User;
import com.coolxer.dao.mysql.entity.UserRole;
import com.coolxer.dao.mysql.entity.WorkOrder;
import com.coolxer.dao.mysql.entity.WorkOrderParticipant;
import com.coolxer.dao.mysql.repository.MenuRepository;
import com.coolxer.dao.mysql.repository.RolePermissionRepository;
import com.coolxer.dao.mysql.repository.RoleRepository;
import com.coolxer.dao.mysql.repository.UserRoleRepository;
import com.coolxer.dao.mysql.repository.WorkOrderParticipantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class WorkOrderAccessServiceTest {

    private UserRoleRepository userRoleRepository;
    private RoleRepository roleRepository;
    private MenuRepository menuRepository;
    private RolePermissionRepository rolePermissionRepository;
    private WorkOrderParticipantRepository participantRepository;
    private WorkOrderAccessService service;

    @BeforeEach
    void setUp() {
        userRoleRepository = mock(UserRoleRepository.class);
        roleRepository = mock(RoleRepository.class);
        menuRepository = mock(MenuRepository.class);
        rolePermissionRepository = mock(RolePermissionRepository.class);
        participantRepository = mock(WorkOrderParticipantRepository.class);
        service = new WorkOrderAccessService(userRoleRepository, roleRepository,
                menuRepository, rolePermissionRepository, participantRepository);
    }

    @Test
    void superAdminUserFlagCanViewUnrelatedTicket() {
        User user = user(1, true);

        assertThat(service.isSuperAdmin(user)).isTrue();
        assertThat(service.canView(ticket(5, 99), user)).isTrue();
    }

    @Test
    void superAdminRoleCanViewUnrelatedTicket() {
        User user = user(2, false);
        when(userRoleRepository.findByUserId(2))
                .thenReturn(new UserRole().setUserId(2).setRoleId(8));
        Role role = new Role();
        role.setId(8);
        role.setIsSuperAdmin(true);
        when(roleRepository.findById(8)).thenReturn(role);

        assertThat(service.isSuperAdmin(user)).isTrue();
        assertThat(service.canView(ticket(5, 99), user)).isTrue();
    }

    @Test
    void manageMenuDoesNotGrantUnrelatedTicketVisibility() {
        User user = user(3, false);
        when(userRoleRepository.findByUserId(3))
                .thenReturn(new UserRole().setUserId(3).setRoleId(9));
        Role role = new Role();
        role.setId(9);
        role.setIsSuperAdmin(false);
        when(roleRepository.findById(9)).thenReturn(role);
        Menu menu = new Menu();
        menu.setId(88);
        when(menuRepository.findFirstByTypeAndParams(MenuType.LOW_CODE_PAGE, "work-order-manage"))
                .thenReturn(Optional.of(menu));
        when(rolePermissionRepository.findByRoleIdAndPermissionId(9, 88))
                .thenReturn(new RolePermission(9, 88));
        when(participantRepository.findByWorkOrderIdOrderByIdAsc(5)).thenReturn(List.of());

        assertThat(service.canManage(user)).isTrue();
        assertThat(service.isSuperAdmin(user)).isFalse();
        assertThat(service.canView(ticket(5, 99), user)).isFalse();
        assertThat(service.canCancel(ticket(5, 99), user)).isFalse();
        assertThatThrownBy(() -> service.requireView(ticket(5, 99), user))
                .hasMessageContaining("没有权限");
    }

    @Test
    void onlyApplicantOrSuperAdminCanCancel() {
        User applicant = user(5, false);
        User assignee = user(6, false);
        User superAdmin = user(7, true);
        WorkOrder ticket = ticket(9, 5);

        assertThat(service.canCancel(ticket, applicant)).isTrue();
        assertThat(service.canCancel(ticket, assignee)).isFalse();
        assertThat(service.canCancel(ticket, superAdmin)).isTrue();
        assertThatThrownBy(() -> service.requireCancel(ticket, assignee))
                .hasMessageContaining("没有权限");
    }

    @Test
    void applicantAndParticipantsCanViewRelatedTicket() {
        User user = user(4, false);
        when(participantRepository.findByWorkOrderIdOrderByIdAsc(5)).thenReturn(List.of(
                new WorkOrderParticipant().setUserId(4).setRole(WorkOrderEnums.ParticipantRole.ASSIGNEE)
                        .setActive(false),
                new WorkOrderParticipant().setUserId(4).setRole(WorkOrderEnums.ParticipantRole.OBSERVER)
                        .setActive(true)));

        assertThat(service.canView(ticket(5, 4), user)).isTrue();
        assertThat(service.canView(ticket(5, 99), user)).isTrue();
    }

    @Test
    void inactiveObserverCannotViewTicket() {
        User user = user(4, false);
        when(participantRepository.findByWorkOrderIdOrderByIdAsc(5)).thenReturn(List.of(
                new WorkOrderParticipant().setUserId(4).setRole(WorkOrderEnums.ParticipantRole.OBSERVER)
                        .setActive(false)));

        assertThat(service.canView(ticket(5, 99), user)).isFalse();
    }

    private User user(Integer id, boolean superAdmin) {
        User user = new User();
        user.setId(id);
        user.setIsSuperAdmin(superAdmin);
        return user;
    }

    private WorkOrder ticket(Integer id, Integer applicantId) {
        WorkOrder ticket = new WorkOrder();
        ticket.setId(id);
        ticket.setApplicantId(applicantId);
        return ticket;
    }
}
