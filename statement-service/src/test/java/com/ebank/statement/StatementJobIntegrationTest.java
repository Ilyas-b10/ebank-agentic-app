package com.ebank.statement;

import com.ebank.statement.batch.StatementRunService;
import com.ebank.statement.batch.StatementRunService.Run;
import com.ebank.statement.clients.EbankOperationsClient;
import com.ebank.statement.clients.MonthlyActivity;
import com.ebank.statement.clients.MonthlyActivity.Operation;
import com.ebank.statement.domain.MonthlyStatement;
import com.ebank.statement.domain.MonthlyStatementRepository;
import com.ebank.statement.domain.OperationType;
import com.ebank.statement.pdf.StatementPdf;
import com.ebank.statement.service.StatementDtos.Detail;
import com.ebank.statement.service.StatementDtos.Line;
import com.ebank.statement.service.StatementQueryService;
import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/** Le job complet sur une vraie base H2 : montants, relance sans doublon, reprise apres une panne. */
@SpringBootTest(properties = {
        "spring.cloud.config.enabled=false",
        "eureka.client.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:statement-test;DB_CLOSE_DELAY=-1"})
class StatementJobIntegrationTest {

    static final YearMonth JANUARY = YearMonth.of(2026, 1);

    @Autowired StatementRunService runs;
    @Autowired MonthlyStatementRepository repository;
    @Autowired StatementQueryService queries;
    @Autowired StatementPdf pdf;
    @MockitoBean EbankOperationsClient ebank;

    static MonthlyActivity activity(String accountId, long customerId, String closing, Operation... ops) {
        return new MonthlyActivity(accountId, customerId, "CURRENT_ACCOUNT", "MAD", new BigDecimal(closing), List.of(ops));
    }

    static Operation op(long id, String date, OperationType type, String amount) {
        return new Operation(id, Instant.parse(date), type, new BigDecimal(amount), "Opération " + id);
    }

    static final MonthlyActivity A = activity("acc-a", 1, "1399.90",
            op(1, "2026-01-05T08:00:00Z", OperationType.CREDIT, "500"),
            op(2, "2026-01-31T22:30:00Z", OperationType.DEBIT, "100.10"));
    static final MonthlyActivity B = activity("acc-b", 2, "10", op(3, "2026-01-10T08:00:00Z", OperationType.CREDIT, "10"));

    @BeforeEach
    void source() {
        repository.deleteAll();
        // deux pages d'un compte : le lecteur doit les enchainer
        when(ebank.monthlyActivity(eq(JANUARY), eq(0), anyInt())).thenReturn(new MonthlyActivity.Page("2026-01", 0, true, 2, List.of(A)));
        when(ebank.monthlyActivity(eq(JANUARY), eq(1), anyInt())).thenReturn(new MonthlyActivity.Page("2026-01", 1, false, 2, List.of(B)));
    }

    @Test
    void computesTotalsAndBalancesThenRerunCreatesNoDuplicate() {
        Run first = runs.run(JANUARY, "TEST");

        assertThat(first.status()).isEqualTo("COMPLETED");
        assertThat(first.read()).isEqualTo(2);
        assertThat(first.created()).isEqualTo(2);
        assertThat(first.existing()).isZero();
        Long id = queries.ofCustomer(1L).get(0).id();
        Detail detail = queries.detail(id, 1L);
        assertThat(detail.statement().openingBalance()).isEqualByComparingTo("1000.00");
        assertThat(detail.statement().totalCredit()).isEqualByComparingTo("500.00");
        assertThat(detail.statement().totalDebit()).isEqualByComparingTo("100.10");
        assertThat(detail.statement().closingBalance()).isEqualByComparingTo("1399.90");
        assertThat(detail.lines()).extracting(Line::balanceAfter)
                .containsExactly(new BigDecimal("1500.00"), new BigDecimal("1399.90"));

        Run second = runs.run(JANUARY, "TEST");

        assertThat(second.created()).isZero();
        assertThat(second.existing()).isEqualTo(2);
        assertThat(repository.count()).isEqualTo(2);
        assertThat(queries.ofCustomer(1L)).singleElement().satisfies(s -> assertThat(s.id()).isEqualTo(id));
        assertThat(runs.history()).extracting(Run::id).startsWith(second.id(), first.id());
    }

    @Test
    void theDatabaseItselfRefusesASecondStatementForTheSameAccountAndMonth() {
        repository.saveAndFlush(statement());
        assertThatThrownBy(() -> repository.saveAndFlush(statement())).isInstanceOf(DataIntegrityViolationException.class);
    }

    static MonthlyStatement statement() {
        return new MonthlyStatement("acc-x", 1L, "CURRENT_ACCOUNT", "MAD", JANUARY, BigDecimal.ZERO, BigDecimal.ONE,
                BigDecimal.ZERO, BigDecimal.ONE, Instant.now(), List.of());
    }

    @Test
    void aFailedRunCanBeRelaunched() {
        when(ebank.monthlyActivity(eq(JANUARY), eq(1), anyInt()))
                .thenThrow(new IllegalStateException("ebank-service arrete"))
                .thenReturn(new MonthlyActivity.Page("2026-01", 1, false, 2, List.of(B)));

        assertThatThrownBy(() -> runs.run(JANUARY, "TEST")).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(runs.history().get(0).status()).isEqualTo("FAILED");

        runs.run(JANUARY, "TEST");
        assertThat(repository.count()).isEqualTo(2);
    }

    @Test
    void theCurrentMonthIsRefused() {
        assertThatThrownBy(() -> runs.run(YearMonth.now(), "TEST")).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST));
    }

    @Test
    void anotherCustomersStatementIsNotFound() {
        runs.run(JANUARY, "TEST");
        Long id = queries.ofCustomer(1L).get(0).id();
        assertThatThrownBy(() -> queries.detail(id, 2L)).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test
    void pdfContainsTheHolderAndTheAmounts() throws Exception {
        runs.run(JANUARY, "TEST");
        Detail detail = queries.detail(queries.ofCustomer(1L).get(0).id(), 1L);

        String text = new PdfTextExtractor(new PdfReader(pdf.render(detail, "Mohamed"))).getTextFromPage(1);

        assertThat(text).contains("janvier 2026", "Titulaire : Mohamed", "1 000,00 MAD", "1 399,90", "100,10", "Libellé");
        assertThat(StatementPdf.filename(detail.statement())).isEqualTo("releve-courant-acca-2026-01.pdf");
    }
}
