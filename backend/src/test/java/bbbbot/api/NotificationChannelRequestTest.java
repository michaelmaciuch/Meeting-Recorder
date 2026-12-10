package bbbbot.api;

import bbbbot.domain.AppUser;
import bbbbot.domain.AppUser.NotifyChannel;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Kanalwahl am Konto (#42) und das alte Feld notifyEmail (#4). */
class NotificationChannelRequestTest {

    @Test
    void kanalWirdUebernommen() {
        assertThat(UserController.channelFrom(new Dtos.NotificationsRequest(null, "both"), NotifyChannel.NONE))
                .isEqualTo(NotifyChannel.BOTH);
        assertThat(UserController.channelFrom(new Dtos.NotificationsRequest(true, "webhook"), NotifyChannel.NONE))
                .as("channel geht vor notifyEmail")
                .isEqualTo(NotifyChannel.WEBHOOK);
    }

    @Test
    void altesFeldSchaltetNurDenMailAnteil() {
        assertThat(UserController.channelFrom(new Dtos.NotificationsRequest(false, null), NotifyChannel.BOTH))
                .isEqualTo(NotifyChannel.WEBHOOK);
        assertThat(UserController.channelFrom(new Dtos.NotificationsRequest(false, null), NotifyChannel.EMAIL))
                .isEqualTo(NotifyChannel.NONE);
        assertThat(UserController.channelFrom(new Dtos.NotificationsRequest(true, null), NotifyChannel.WEBHOOK))
                .isEqualTo(NotifyChannel.BOTH);
        assertThat(UserController.channelFrom(new Dtos.NotificationsRequest(true, null), NotifyChannel.NONE))
                .isEqualTo(NotifyChannel.EMAIL);
    }

    @Test
    void unbekannterOderFehlenderKanal() {
        assertThatThrownBy(() -> UserController.channelFrom(new Dtos.NotificationsRequest(null, "sms"), NotifyChannel.EMAIL))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> UserController.channelFrom(new Dtos.NotificationsRequest(null, null), NotifyChannel.EMAIL))
                .isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void kontoOhneKanalspalteFolgtDemAltenOptOut() {
        AppUser user = AppUser.create("u", "U", "u@example.org");
        assertThat(user.getNotifyChannel()).isEqualTo(NotifyChannel.EMAIL);
        ReflectionTestUtils.setField(user, "notifyEmail", false);
        assertThat(user.getNotifyChannel()).isEqualTo(NotifyChannel.NONE);
        ReflectionTestUtils.setField(user, "notifyChannel", "webhook");
        assertThat(user.getNotifyChannel()).isEqualTo(NotifyChannel.WEBHOOK);
        assertThat(user.isNotifyEmail()).isFalse();
        assertThat(Dtos.UserView.of(user).notifyChannel()).isEqualTo("webhook");
    }
}
