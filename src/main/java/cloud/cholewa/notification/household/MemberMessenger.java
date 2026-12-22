package cloud.cholewa.notification.household;

import cloud.cholewa.notification.household.members.HouseholdRegistryClient.Member;
import cloud.cholewa.notification.household.push.PersonalPush;
import cloud.cholewa.notification.household.sms.SmsApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/**
 * A message for one member of the household, at home or not, in one of two modes:
 * <ul>
 *   <li>{@link #deliver} (HAS-416, owner 2026-11-10): Web Push to that member's browsers; an SMS only when no
 *   browser took it - none subscribed, or all failed - so nobody is left without the message;</li>
 *   <li>{@link #deliverByBoth} (HAS-626, owner 2026-12-22): Web Push and an SMS both, at the same time - for the
 *   reminders nobody may miss.</li>
 * </ul>
 * Never an error:
 * <ul>
 *   <li>{@code PUSH} / {@code SMS} / {@code PUSH_AND_SMS} - delivered that way;</li>
 *   <li>{@code UNREACHABLE} - no browser to post to and no phone: nothing any later attempt can change;</li>
 *   <li>{@code FAILED} - it could have gone and did not (a push failed with no phone to fall back on, an SMS
 *   refused, the SMS switched off): another attempt may deliver it.</li>
 * </ul>
 * The push or the SMS switched off is no push or no SMS; the text is never logged.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MemberMessenger {

    public enum Delivery {
        PUSH, SMS, PUSH_AND_SMS, UNREACHABLE, FAILED;

        public boolean delivered() {
            return this == PUSH || this == SMS || this == PUSH_AND_SMS;
        }
    }

    private final ObjectProvider<PersonalPush> personalPush;
    private final ObjectProvider<SmsApiClient> smsApiClient;

    public Mono<Delivery> deliver(final Member member, final PersonalMessage message) {
        return push(member, message)
            .flatMap(pushed -> textUnlessPushed(member, message, pushed));
    }

    private Mono<Delivery> textUnlessPushed(final Member member, final PersonalMessage message,
                                            final PersonalPush.Result pushed) {
        return Mono.just(pushed)
            .filter(result -> result != PersonalPush.Result.DELIVERED)
            .flatMap(notPushed -> text(member, message))
            .map(texted -> resultOf(pushed, texted))
            .defaultIfEmpty(Delivery.PUSH);
    }

    public Mono<Delivery> deliverByBoth(final Member member, final PersonalMessage message) {
        return Mono.zip(push(member, message), text(member, message), MemberMessenger::resultOf);
    }

    private Mono<PersonalPush.Result> push(final Member member, final PersonalMessage message) {
        return Mono.justOrEmpty(personalPush.getIfAvailable())
            .flatMap(push -> push.send(member.name(), message))
            .defaultIfEmpty(PersonalPush.Result.NO_SUBSCRIPTION);
    }

    //SMS, FAILED, or UNREACHABLE without a phone
    private Mono<Delivery> text(final Member member, final PersonalMessage message) {
        return Mono.justOrEmpty(member.phone())
            .filter(phone -> !phone.isBlank())
            .flatMap(phone -> textTo(member, phone, message))
            .defaultIfEmpty(Delivery.UNREACHABLE);
    }

    private Mono<Delivery> textTo(final Member member, final String phone, final PersonalMessage message) {
        return Mono.justOrEmpty(smsApiClient.getIfAvailable())
            .switchIfEmpty(Mono.fromRunnable(() -> log.warn(
                "A message for [{}] was not texted: the SMS is switched off (household.sms.enabled)", member.name())))
            .flatMap(client -> client.send(member.name(), phone, message.sms()))
            .map(accepted -> Boolean.TRUE.equals(accepted) ? Delivery.SMS : Delivery.FAILED)
            .defaultIfEmpty(Delivery.FAILED);
    }

    //without a phone it is unreachable, unless a push could have gone and failed - then the next attempt may deliver it
    private static Delivery resultOf(final PersonalPush.Result pushed, final Delivery texted) {
        if (pushed == PersonalPush.Result.DELIVERED) {
            return texted == Delivery.SMS ? Delivery.PUSH_AND_SMS : Delivery.PUSH;
        }
        return texted == Delivery.UNREACHABLE && pushed == PersonalPush.Result.FAILED ? Delivery.FAILED : texted;
    }
}
