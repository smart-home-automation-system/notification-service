package cloud.cholewa.notification.household.waste;

import cloud.cholewa.home.model.WasteCollection;
import cloud.cholewa.home.model.WasteFraction;
import cloud.cholewa.notification.household.waste.WasteReminder.Kind;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.test.StepVerifier;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

//The waste collections of database-service 0.31.0 over a real HTTP exchange (HAS-626)
class WasteCollectionsClientTest {

    private static final LocalDate FROM = LocalDate.of(2027, 1, 9);
    private static final LocalDate TO = LocalDate.of(2027, 1, 24);

    private MockWebServer server;
    private WasteCollectionsClient sut;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.start();
        sut = new WasteCollectionsClient(WebClient.builder().baseUrl(server.url("/").toString()).build());
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    //a mark left out is not set
    @Test
    void should_read_the_days_of_a_range_with_their_marks() throws InterruptedException {
        server.enqueue(json("""
            [{"date":"2027-01-11","fractions":["mixed","christmas trees"],"advanceRemindedAt":"2027-01-09T09:03:12.123456",
              "unknown":"a field of a newer database-service"}]"""));

        sut.collections(FROM, TO).as(StepVerifier::create)
            .expectNext(List.of(new WasteCollection().date(LocalDate.of(2027, 1, 11))
                .fractions(List.of(WasteFraction.MIXED, WasteFraction.CHRISTMAS_TREES))
                .advanceRemindedAt(LocalDateTime.of(2027, 1, 9, 9, 3, 12, 123456000))))
            .verifyComplete();

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("GET");
        assertThat(request.getUrl().encodedPath()).isEqualTo("/home/household/waste/collections");
        assertThat(request.getUrl().queryParameter("from")).isEqualTo("2027-01-09");
        assertThat(request.getUrl().queryParameter("to")).isEqualTo("2027-01-24");
    }

    @Test
    void should_read_the_recipients() throws InterruptedException {
        server.enqueue(json("[\"Borys\",\"Liwia\"]"));

        sut.recipients().as(StepVerifier::create).expectNext(List.of("Borys", "Liwia")).verifyComplete();

        assertThat(server.takeRequest().getUrl().encodedPath()).isEqualTo("/home/household/waste/recipients");
    }

    @Test
    void should_mark_a_reminder_by_its_day_and_kind() throws InterruptedException {
        server.enqueue(new MockResponse.Builder().code(204).build());

        sut.markReminded(new WasteReminder(Kind.EVENING, LocalDate.of(2027, 1, 11), List.of(WasteFraction.MIXED)))
            .as(StepVerifier::create).verifyComplete();

        final RecordedRequest request = server.takeRequest();
        assertThat(request.getMethod()).isEqualTo("PUT");
        assertThat(request.getUrl().encodedPath()).isEqualTo("/home/household/waste/collections/2027-01-11/reminded");
        assertThat(request.getUrl().queryParameter("kind")).isEqualTo("evening");
    }

    //never an empty schedule: a reminder would be missed without a word
    @Test
    void should_take_an_error_no_body_or_an_incomplete_day_as_a_failed_call() {
        server.enqueue(new MockResponse.Builder().code(503).build());
        server.enqueue(new MockResponse.Builder().code(200).build());
        server.enqueue(json("[{}]"));
        server.enqueue(json("[{\"date\":\"2027-01-11\",\"fractions\":[]}]"));
        server.enqueue(json("[{\"date\":\"2027-01-11\"}]"));

        sut.collections(FROM, TO).as(StepVerifier::create).expectErrorMessage("database-service answered 503").verify();
        sut.collections(FROM, TO).as(StepVerifier::create)
            .expectErrorMessage("database-service answered without a list").verify();
        sut.collections(FROM, TO).as(StepVerifier::create)
            .expectErrorMessage("database-service answered a waste collection without its date or fractions").verify();
        sut.collections(FROM, TO).as(StepVerifier::create)
            .expectErrorMessage("database-service answered a waste collection without its date or fractions").verify();
        sut.collections(FROM, TO).as(StepVerifier::create)
            .expectErrorMessage("database-service answered a waste collection without its date or fractions").verify();
    }

    @Test
    void should_fail_when_the_recipients_or_the_marking_do() {
        server.enqueue(new MockResponse.Builder().code(500).build());
        server.enqueue(new MockResponse.Builder().code(200).build());
        server.enqueue(new MockResponse.Builder().code(404).build());

        sut.recipients().as(StepVerifier::create).expectErrorMessage("database-service answered 500").verify();
        sut.recipients().as(StepVerifier::create).expectErrorMessage("database-service answered without a list").verify();
        sut.markReminded(new WasteReminder(Kind.ADVANCE, FROM, List.of(WasteFraction.BIO))).as(StepVerifier::create)
            .expectErrorMessage("database-service answered 404").verify();
    }

    private static MockResponse json(final String body) {
        return new MockResponse.Builder().code(200).setHeader("Content-Type", "application/json").body(body).build();
    }
}
