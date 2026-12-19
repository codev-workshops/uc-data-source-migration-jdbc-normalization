package com.workshop.loanservice.benchmark;

import com.workshop.loanservice.migration.ReconciliationScript;
import com.workshop.loanservice.migration.ReconciliationScript.Block;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fast guard for {@link SchemaQueryBenchmark}: on a small generated data set, both schemas
 * hold the same data and each legacy/modern query pair returns the same answer, with and
 * without the extra legacy indexes. Runs with every {@code ./mvnw test}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class QueryPairEquivalenceTest {

    private BenchmarkDatabase db;

    @BeforeAll
    void createDatabase() {
        db = BenchmarkDatabase.create(1_000);
    }

    @AfterAll
    void closeDatabase() {
        db.close();
    }

    Stream<QueryPair> pairs() {
        return QueryPair.all(db).stream();
    }

    Stream<Block> reconciliationChecks() {
        return ReconciliationScript.load().values().stream().filter(Block::isCheck);
    }

    @Test
    void generatesTheRequestedVolume() {
        assertThat(db.query("SELECT COUNT(*) FROM CDW_PMT_HIST")).containsExactly(List.of("1000"));
        assertThat(db.query("SELECT COUNT(*) FROM payments")).containsExactly(List.of("1000"));
        assertThat(db.query("SELECT COUNT(*) FROM loan_accounts")).containsExactly(List.of("100"));
        assertThat(db.query("SELECT COUNT(*) FROM borrowers")).containsExactly(List.of("10"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("reconciliationChecks")
    void bothSchemasHoldTheSameData(Block check) {
        assertThat(db.query(check.sql())).as(check.id()).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("pairs")
    void legacyAndModernQueriesReturnTheSameAnswer(QueryPair pair) {
        List<List<Object>> modern = db.query(pair.modern());
        assertThat(modern).isNotEmpty();
        assertThat(modern.get(0)).doesNotContainNull();
        assertThat(db.query(pair.legacy())).isEqualTo(modern);
        assertThat(db.query(pair.legacy(3))).isEqualTo(modern);
        assertThat(db.query(pair.modern(3))).isEqualTo(modern);
    }

    @Test
    void legacyIndexesDoNotChangeAnswers() {
        try (BenchmarkDatabase indexed = BenchmarkDatabase.create(1_000)) {
            indexed.addLegacyIndexes();
            for (QueryPair pair : QueryPair.all(indexed)) {
                assertThat(indexed.query(pair.legacy())).as(pair.name()).isEqualTo(indexed.query(pair.modern()));
            }
        }
    }
}
