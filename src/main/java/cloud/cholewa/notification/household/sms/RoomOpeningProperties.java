package cloud.cholewa.notification.household.sms;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * The SMS of the alarm of a room opening left open in the cold (HAS-546, the rule of the garage gate): {@code
 * sms-members} - the members of the household registry, by name and whatever the case, who are texted the first message
 * of an alarm, at home or not. The names come from the manifest, never from this repository; none set is no SMS of a
 * room opening alarm (a WARN).
 */
@ConfigurationProperties(prefix = "household.room-opening")
public record RoomOpeningProperties(List<String> smsMembers) {

    public RoomOpeningProperties {
        smsMembers = smsMembers == null ? List.of() : List.copyOf(smsMembers);
    }
}
