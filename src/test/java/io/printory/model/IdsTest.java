package io.printory.model;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IdsTest {

    @Test
    void producesVersionSevenVariantTwoIdsWithTheCurrentTime() {
        var before = System.currentTimeMillis();
        var id = Ids.next();
        var after = System.currentTimeMillis();
        assertThat(id.version()).isEqualTo(7);
        assertThat(id.variant()).isEqualTo(2);
        // A borrowed millisecond can only run ahead of the clock, never behind it.
        assertThat(id.getMostSignificantBits() >>> 16).isGreaterThanOrEqualTo(before);
        assertThat(id.getMostSignificantBits() >>> 16).isLessThanOrEqualTo(after + 5);
        assertThat(id.toString()).matches("[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    }

    @Test
    void staysStrictlyOrderedWithinAMillisecondAndWhenTheClockStepsBack() {
        var ids = new ArrayList<String>();
        long now = 1_900_000_000_000L;
        for (int i = 0; i < 6_000; i++) {
            ids.add(Ids.next(now).toString());
        }
        ids.add(Ids.next(now - 60_000).toString());
        ids.add(Ids.next(now + 1).toString());
        assertThat(ids).isSorted().doesNotHaveDuplicates();
    }

    @Test
    void generatesUniqueIdsAcrossThreads() throws Exception {
        try (var pool = Executors.newFixedThreadPool(8)) {
            var tasks = IntStream.range(0, 8).<Callable<List<String>>>mapToObj(_ -> () ->
                    IntStream.range(0, 2_000).mapToObj(_ -> Ids.next().toString()).toList()).toList();
            var all = new HashSet<String>();
            for (var result : pool.invokeAll(tasks)) {
                all.addAll(result.get());
            }
            assertThat(all).hasSize(16_000);
        }
    }
}
