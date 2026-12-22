package cloud.cholewa.notification.household.waste;

import cloud.cholewa.commons.error.DownstreamErrors;
import cloud.cholewa.home.model.WasteCollection;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * The waste collections of database-service >= 0.31.0 (HAS-624, HAS-625) over k8s DNS, on the WebClient of the
 * registry: the collection days of a range with their marks, the names of the recipients of the reminders and the
 * marking of a reminder that went. What a failing database-service says goes to the log; no body, or a day without its
 * date or its fractions, is a failed call - never an empty schedule.
 */
@Slf4j
@Component
class WasteCollectionsClient {

    private static final ParameterizedTypeReference<List<WasteCollection>> COLLECTIONS =
        new ParameterizedTypeReference<>() {
        };
    private static final ParameterizedTypeReference<List<String>> NAMES = new ParameterizedTypeReference<>() {
    };

    private final WebClient databaseWebClient;

    WasteCollectionsClient(@Qualifier("databaseWebClient") final WebClient databaseWebClient) {
        this.databaseWebClient = databaseWebClient;
    }

    /** The collection days from {@code from}, included, to {@code to}, **not included** - as database-service reads them. */
    Mono<List<WasteCollection>> collections(final LocalDate from, final LocalDate to) {
        return databaseWebClient.get()
            .uri("/home/household/waste/collections?from={from}&to={to}", from, to)
            .retrieve()
            .onStatus(HttpStatusCode::isError, response -> failure(response, "the read of the waste collections"))
            .bodyToMono(COLLECTIONS)
            .switchIfEmpty(Mono.error(() -> new IllegalStateException("database-service answered without a list")))
            .filter(found -> found.stream().allMatch(WasteCollectionsClient::complete))
            .switchIfEmpty(Mono.error(() -> new IllegalStateException(
                "database-service answered a waste collection without its date or fractions")));
    }

    Mono<List<String>> recipients() {
        return databaseWebClient.get()
            .uri("/home/household/waste/recipients")
            .retrieve()
            .onStatus(HttpStatusCode::isError, response -> failure(response, "the read of the waste recipients"))
            .bodyToMono(NAMES)
            .switchIfEmpty(Mono.error(() -> new IllegalStateException("database-service answered without a list")));
    }

    /** Set once there: a repeated mark keeps the first time. */
    Mono<Void> markReminded(final WasteReminder reminder) {
        return databaseWebClient.put()
            .uri("/home/household/waste/collections/{date}/reminded?kind={kind}", reminder.date(),
                reminder.kind().getValue())
            .retrieve()
            .onStatus(HttpStatusCode::isError, response -> failure(response, "the marking of a waste reminder"))
            .toBodilessEntity()
            .then();
    }

    //the model calls both mandatory, and Jackson still leaves out what an answer did not send
    private static boolean complete(final WasteCollection collection) {
        return Optional.of(collection).map(WasteCollection::getDate).isPresent()
            && Optional.of(collection).map(WasteCollection::getFractions)
                .filter(fractions -> !fractions.isEmpty()).isPresent();
    }

    private static Mono<IllegalStateException> failure(final ClientResponse response, final String what) {
        return DownstreamErrors.read(response)
            .map(error -> {
                log.warn("database-service answered {} to {}: {}", error.status().value(), what, error.errors());
                return new IllegalStateException("database-service answered " + error.status().value());
            });
    }
}
