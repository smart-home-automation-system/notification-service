package cloud.cholewa.notification.household.waste;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

/**
 * The pass of the waste collection reminders by hand (HAS-626), next to {@code /requests/remind} and like it
 * deliberately not routed by the gateway (a port-forward reaches it). It sends only what is due at that moment and not
 * marked yet - to real people - and answers 202 with what it did.
 */
@RestController
@RequiredArgsConstructor
class WasteController {

    private final WasteReminders reminders;

    @PostMapping("waste/remind")
    Mono<ResponseEntity<WasteReminders.Outcome>> remind() {
        return reminders.run().map(outcome -> ResponseEntity.status(HttpStatus.ACCEPTED).body(outcome));
    }
}
