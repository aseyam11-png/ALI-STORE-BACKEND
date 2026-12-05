package com.store.notification.service;

import com.store.common.exception.ForbiddenException;
import com.store.common.exception.ResourceNotFoundException;
import com.store.notification.dto.SendNotificationRequest;
import com.store.notification.entity.Notification;
import com.store.notification.repository.NotificationRepository;
import com.store.user.entity.Role;
import com.store.user.entity.User;
import com.store.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class NotificationServiceRecipientTest {

    @Mock
    private NotificationRepository notificationRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private NotificationService notificationService;

    @Test
    void sendsNotificationToAnEnabledCustomerAndPersistsTheRecipient() {
        when(userRepository.findByIdForUpdate(42L))
                .thenReturn(Optional.of(user(true, "ROLE_CUSTOMER")));
        when(notificationRepository.save(any(Notification.class))).thenAnswer(invocation -> {
            Notification notification = invocation.getArgument(0);
            notification.setId(7L);
            notification.setCreatedAt(LocalDateTime.of(2026, 12, 5, 12, 0));
            return notification;
        });

        var response = notificationService.sendNotification(request());

        ArgumentCaptor<Notification> saved = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).save(saved.capture());
        verify(userRepository).findByIdForUpdate(42L);
        assertEquals(42L, saved.getValue().getUserId());
        assertEquals(7L, response.getId());
        assertEquals(42L, response.getUserId());
        assertEquals("Order update", response.getTitle());
        assertEquals("Your order has been updated.", response.getMessage());
    }

    @Test
    void rejectsDisabledCustomerWithoutSaving() {
        when(userRepository.findByIdForUpdate(42L))
                .thenReturn(Optional.of(user(false, "ROLE_CUSTOMER")));

        assertThrows(
                ForbiddenException.class,
                () -> notificationService.sendNotification(request()));

        verify(notificationRepository, never()).save(any(Notification.class));
    }

    @Test
    void rejectsAdministratorAsNotificationRecipient() {
        when(userRepository.findByIdForUpdate(42L))
                .thenReturn(Optional.of(user(true, "ROLE_ADMIN")));

        assertThrows(
                ForbiddenException.class,
                () -> notificationService.sendNotification(request()));

        verify(notificationRepository, never()).save(any(Notification.class));
    }

    @Test
    void rejectsMissingRecipientWithoutSaving() {
        when(userRepository.findByIdForUpdate(42L)).thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> notificationService.sendNotification(request()));

        verifyNoInteractions(notificationRepository);
    }

    private static SendNotificationRequest request() {
        SendNotificationRequest request = new SendNotificationRequest();
        request.setUserId(42L);
        request.setTitle("Order update");
        request.setMessage("Your order has been updated.");
        return request;
    }

    private static User user(boolean enabled, String roleName) {
        return User.builder()
                .firstName("Test")
                .lastName("Customer")
                .email("customer@example.com")
                .password("not-used")
                .isEnabled(enabled)
                .role(Role.builder().name(roleName).build())
                .build();
    }
}
