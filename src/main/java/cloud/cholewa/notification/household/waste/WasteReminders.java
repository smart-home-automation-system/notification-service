package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteCollection;
import cloud.cholewa.notification.household.MemberMessenger;
import cloud.cholewa.notification.household.MemberMessenger.Delivery;
import cloud.cholewa.notification.household.PersonalMessage;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient;
import cloud.cholewa.notification.household.members.HouseholdRegistryClient.Member;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The reminders of the waste collections (HAS-626, epic HAS-622, owner 2026-12-22): an advance and an evening one for
 * every collection day ({@link WasteReminder}), each sent once to the members named in database-service, at home or
 * not - never repeated, also when nobody confirmed.
 * <ul>
 *   <li>One pass at a time ({@link #running}): the schedule and the manual trigger never tell the same twice.</li>
 *   <li>All recipients at once; a failure of one is an ERROR and never stops the others. A reminder at least one of
 *   them took is marked in database-service and never goes again - the one it failed for is not retried; one nobody
 *   took is tried again by the next pass until its cut-off.</li>
 *   <li>**What went is remembered here until it is marked** ({@link #told}): a marking that fails, or a pass cut off
 *   before it, is only marked by the next pass, never told again - a pass comes every 5 min, and without it a
 *   database-service that answers the reads and refuses the marks would text everybody all day. Lost with the pod:
 *   then that reminder may go once more (accepted, as for the household requests).</li>
 *   <li>A recipient not in the registry, switched off, or with neither a browser nor a phone is a WARN; no recipient
 *   at all is one WARN a pass that had something to send.</li>
 * </ul>
 * Never fails: what goes wrong is logged and the pass answers what it did. The text is never logged - the date, the
 * kind and the member are.
 */
@Slf4j
@Component
public class WasteReminders {

    static final int DAYS_AHEAD = 14;

    private final WasteCollectionsClient collections;
    private final HouseholdRegistryClient registry;
    private final MemberMessenger messenger;
    private final WasteProperties properties;
    private final Clock clock;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<WasteReminder.Key> told = ConcurrentHashMap.newKeySet();

    WasteReminders(
        final WasteCollectionsClient collections,
        final HouseholdRegistryClient registry,
        final MemberMessenger messenger,
        final WasteProperties properties,
        @Qualifier("wasteClock") final Clock clock
    ) {
        this.collections = collections;
        this.registry = registry;
        this.messenger = messenger;
        this.properties = properties;
        this.clock = clock;
    }

    /** What a pass did: the members a reminder reached and the reminders marked. */
    public record Outcome(long messages, long marked) {

        static final Outcome NOTHING = new Outcome(0, 0);

        Outcome plus(final Outcome other) {
            return new Outcome(messages + other.messages, marked + other.marked);
        }
    }

    public Mono<Outcome> run() {
        return Mono.fromSupplier(() -> running.compareAndSet(false, true))
            .filter(Boolean::booleanValue)
            .flatMap(acquired -> guarded())
            .switchIfEmpty(Mono.fromSupplier(WasteReminders::busy));
    }

    private Mono<Outcome> guarded() {
        return Mono.defer(this::remind)
            .onErrorResume(WasteReminders::failed)
            .doFinally(signal -> running.set(false));
    }

    private Mono<Outcome> remind() {
        final LocalDateTime now = LocalDateTime.now(clock);
        final LocalDate today = now.toLocalDate();
        told.removeIf(key -> key.date().isBefore(today));
        //the end of the range is not included
        return collections.collections(today, today.plusDays(DAYS_AHEAD + 1L))
            .flatMap(found -> handle(found, now));
    }

    private Mono<Outcome> handle(final List<WasteCollection> found, final LocalDateTime now) {
        final List<WasteReminder> due = WasteReminder.due(found, now, properties);
        final List<WasteReminder> toMark = due.stream().filter(reminder -> told.contains(reminder.key())).toList();
        final List<WasteReminder> toTell = due.stream().filter(reminder -> !told.contains(reminder.key())).toList();
        return Flux.concat(markAll(toMark), tellAll(toTell)).reduce(Outcome.NOTHING, Outcome::plus);
    }

    private Mono<Outcome> markAll(final List<WasteReminder> reminders) {
        return Flux.fromIterable(reminders)
            .concatMap(this::mark)
            .reduce(Outcome.NOTHING, Outcome::plus);
    }

    private Mono<Outcome> tellAll(final List<WasteReminder> reminders) {
        return Mono.just(reminders)
            .filter(list -> !list.isEmpty())
            .flatMap(list -> recipients())
            .flatMap(members -> tellAll(reminders, members));
    }

    private Mono<List<Member>> recipients() {
        return Mono.zip(collections.recipients(), registry.members(), WasteReminders::recipientsOf);
    }

    private static List<Member> recipientsOf(final List<String> names, final List<Member> members) {
        if (names.isEmpty()) {
            log.warn("A waste collection reminder is due and nobody is set to get it: no recipients in database-service");
        }
        return names.stream()
            .map(name -> recipientOf(name, members))
            .flatMap(Optional::stream)
            .toList();
    }

    private static Optional<Member> recipientOf(final String name, final List<Member> members) {
        final Optional<Member> recipient = members.stream()
            .filter(member -> Objects.nonNull(member.name()) && member.name().equalsIgnoreCase(name))
            .filter(Member::switchedOn)
            .findFirst();
        if (recipient.isEmpty()) {
            log.warn("[{}] gets no waste collection reminder: not a member switched on", name);
        }
        return recipient;
    }

    private Mono<Outcome> tellAll(final List<WasteReminder> reminders, final List<Member> members) {
        return Flux.fromIterable(reminders)
            .concatMap(reminder -> tell(reminder, members))
            .reduce(Outcome.NOTHING, Outcome::plus);
    }

    private Mono<Outcome> tell(final WasteReminder reminder, final List<Member> members) {
        final PersonalMessage message = WasteReminderText.of(reminder);
        return Flux.fromIterable(members)
            .flatMap(member -> tellOne(reminder, message, member))
            .filter(Delivery::delivered)
            .count()
            .filter(delivered -> delivered > 0)
            .flatMap(delivered -> markDelivered(reminder, delivered))
            .defaultIfEmpty(Outcome.NOTHING);
    }

    //it reached them, whatever the marking comes to
    private Mono<Outcome> markDelivered(final WasteReminder reminder, final long delivered) {
        return mark(reminder).map(new Outcome(delivered, 0)::plus);
    }

    private Mono<Delivery> tellOne(final WasteReminder reminder, final PersonalMessage message, final Member member) {
        return Mono.defer(() -> send(reminder, message, member))
            .onErrorResume(failure -> {
                log.error("The {} waste reminder of {} for [{}] broke - {}: {}", reminder.kind().getValue(),
                    reminder.date(), member.name(), failure.getClass().getSimpleName(), failure.getMessage());
                return Mono.just(Delivery.FAILED);
            })
            .doOnNext(delivery -> note(reminder, member, delivery));
    }

    private Mono<Delivery> send(final WasteReminder reminder, final PersonalMessage message, final Member member) {
        return reminder.byBoth() ? messenger.deliverByBoth(member, message) : messenger.deliver(member, message);
    }

    private void note(final WasteReminder reminder, final Member member, final Delivery delivery) {
        final String kind = reminder.kind().getValue();
        switch (delivery) {
            case PUSH, SMS, PUSH_AND_SMS -> {
                told.add(reminder.key());
                log.info("The {} waste reminder of {} delivered to [{}] by {}", kind, reminder.date(), member.name(),
                    delivery);
            }
            case UNREACHABLE -> log.warn("The {} waste reminder of {} cannot reach [{}]: no browser subscribed and no phone",
                kind, reminder.date(), member.name());
            case FAILED -> log.error("The {} waste reminder of {} was not delivered to [{}]", kind, reminder.date(),
                member.name());
        }
    }

    private Mono<Outcome> mark(final WasteReminder reminder) {
        return collections.markReminded(reminder)
            .then(Mono.fromSupplier(() -> marked(reminder)))
            .onErrorResume(failure -> {
                log.error("The {} waste reminder of {} went and is not marked - marked again by the next pass: {}",
                    reminder.kind().getValue(), reminder.date(), failure.getMessage());
                return Mono.just(Outcome.NOTHING);
            });
    }

    private Outcome marked(final WasteReminder reminder) {
        told.remove(reminder.key());
        log.info("The {} waste reminder of {} marked", reminder.kind().getValue(), reminder.date());
        return new Outcome(0, 1);
    }

    private static Outcome busy() {
        log.warn("The waste collection reminders run already: this pass does nothing");
        return Outcome.NOTHING;
    }

    private static Mono<Outcome> failed(final Throwable failure) {
        log.error("The waste collection reminders failed - {}: {}", failure.getClass().getSimpleName(),
            failure.getMessage());
        return Mono.just(Outcome.NOTHING);
    }
}
