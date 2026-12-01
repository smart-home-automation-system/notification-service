package cloud.cholewa.notification.household.sms;

import cloud.cholewa.home.model.HouseholdNotification;
import cloud.cholewa.notification.household.HouseholdMessages;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient.Member;
import cloud.cholewa.notification.household.members.PresentMembersClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Who gets the SMS of a household message (HAS-275): the members presence-service says are at home, who
 * are switched on in the registry and have a phone. The names are matched as the registry keeps them unique,
 * whatever the case.
 * <p>
 * **Asked at most once a minute** ({@link #CACHED_FOR}): the SMS and the line of the Discord message that
 * names who was texted ask both, at the same moment, for the same message. A failed read is not kept - the
 * next message asks again - and fails the caller: no SMS goes out then, never one to everybody instead.
 * <p>
 * **The alarm of a garage gate goes to the members named for it** (HAS-472, {@code household.garage.sms-members}, owner
 * 2026-11-18: two of the household), at home or not, each switched on with a phone; the registry is read for each
 * such alarm - a rare message, never cached.
 * <p>
 * **The alarm of a room opening left open in the cold goes the same way** (HAS-546, {@code
 * household.room-opening.sms-members}): to the members named for it, at home or not. The alarm of the driveway gate
 * left open goes to the members named for a garage alarm (HAS-551, owner 2026-11-28).
 * <p>
 * **A fire alarm goes to every member switched on with a phone** (HAS-462), at home or not - read the same way, for
 * each message, never cached.
 */
public class SmsRecipients {

    static final Duration CACHED_FOR = Duration.ofSeconds(60);

    private final Mono<List<Recipient>> recipients;
    private final HouseholdRegistryClient registry;
    private final Set<String> garageMembers;
    private final Set<String> roomOpeningMembers;

    public SmsRecipients(final PresentMembersClient presentMembers, final HouseholdRegistryClient registry,
                         final List<String> garageMembers, final List<String> roomOpeningMembers) {
        this.recipients = Mono.defer(() -> Mono.zip(presentMembers.present(), registry.members())
                .map(both -> recipientsOf(both.getT1(), both.getT2())))
            .cache(found -> CACHED_FOR, failure -> Duration.ZERO, () -> Duration.ZERO);
        this.registry = registry;
        this.garageMembers = namesOf(garageMembers);
        this.roomOpeningMembers = namesOf(roomOpeningMembers);
    }

    private static Set<String> namesOf(final List<String> members) {
        return members.stream()
            .map(name -> name.strip().toLowerCase(Locale.ROOT))
            .filter(name -> !name.isEmpty())
            .collect(Collectors.toUnmodifiableSet());
    }

    public Mono<List<Recipient>> recipients() {
        return recipients;
    }

    /**
     * Who the SMS of this message goes to: every member with a phone for a fire alarm, the members named for a garage
     * alarm or the alarm of the driveway gate (HAS-551), the members named for a room opening alarm (HAS-546), the
     * members at home otherwise.
     */
    public Mono<List<Recipient>> of(final HouseholdNotification notification) {
        return Mono.just(notification)
            .filter(HouseholdMessages::isFire)
            .flatMap(fire -> everybody())
            .switchIfEmpty(named(notification))
            .switchIfEmpty(Mono.defer(() -> recipients));
    }

    private Mono<List<Recipient>> named(final HouseholdNotification notification) {
        return Mono.justOrEmpty(namedFor(notification)).flatMap(this::recipientsNamed);
    }

    private Mono<List<Recipient>> everybody() {
        return registry.members().map(SmsRecipients::everybodyOf);
    }

    //the members the manifest names for an alarm: of a garage gate (HAS-472) and of the driveway gate (HAS-551), of a
    //room opening (HAS-546)
    private Optional<Set<String>> namedFor(final HouseholdNotification notification) {
        if (HouseholdMessages.isGarageAlarm(notification) || HouseholdMessages.isDrivewayGateAlarm(notification)) {
            return Optional.of(garageMembers);
        }
        return HouseholdMessages.isRoomOpeningAlarm(notification) ? Optional.of(roomOpeningMembers) : Optional.empty();
    }

    private Mono<List<Recipient>> recipientsNamed(final Set<String> named) {
        return registry.members().map(members -> namedRecipientsOf(named, members));
    }

    //a fire alarm (HAS-462): every member switched on with a phone, whoever is at home
    static List<Recipient> everybodyOf(final List<Member> members) {
        return members.stream()
            .filter(member -> member.name() != null && member.switchedOn() && hasPhone(member))
            .map(member -> new Recipient(member.name(), member.phone()))
            .toList();
    }

    private static List<Recipient> namedRecipientsOf(final Set<String> named, final List<Member> members) {
        return members.stream()
            .filter(member -> member.name() != null && named.contains(member.name().toLowerCase(Locale.ROOT)))
            .filter(member -> member.switchedOn() && hasPhone(member))
            .map(member -> new Recipient(member.name(), member.phone()))
            .toList();
    }

    /** The administrators of the household with a phone, at home or not - the SMS of the smoke test. */
    static List<Recipient> administratorsOf(final List<Member> members) {
        return members.stream()
            .filter(member -> member.switchedOn() && member.admin() && hasPhone(member))
            .map(member -> new Recipient(member.name(), member.phone()))
            .toList();
    }

    static List<Recipient> recipientsOf(final List<String> present, final List<Member> members) {
        final Set<String> atHome = present.stream()
            .map(name -> name.toLowerCase(Locale.ROOT))
            .collect(Collectors.toSet());
        return members.stream()
            .filter(member -> member.name() != null && atHome.contains(member.name().toLowerCase(Locale.ROOT)))
            .filter(member -> member.switchedOn() && hasPhone(member))
            .map(member -> new Recipient(member.name(), member.phone()))
            .toList();
    }

    private static boolean hasPhone(final Member member) {
        return member.phone() != null && !member.phone().isBlank();
    }

    /** A member and the number the SMS goes to - the number is never logged. */
    public record Recipient(String name, String phone) {

        @Override
        public String toString() {
            return "Recipient[" + name + "]";
        }
    }
}
