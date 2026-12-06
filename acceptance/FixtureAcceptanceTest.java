import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Fault injection into copies of one good capture. Run against the supplied nine-step fixture. */
public final class FixtureAcceptanceTest {
    private final List<FixtureAcceptance.Step> plan;
    private final List<String> original;
    private int rejected;

    private FixtureAcceptanceTest(List<FixtureAcceptance.Step> plan, List<String> original) {
        this.plan = plan;
        this.original = original;
    }

    private static int index(List<String> rows, String kind, String step) {
        String prefix = kind + "\t" + step + "\t";
        for (int i = 1; i < rows.size(); i++) {
            if (rows.get(i).startsWith(prefix)) return i;
        }
        throw new AssertionError("baseline missing " + kind + " " + step);
    }

    private static void changeEvent(List<String> rows, int field, String value) {
        int at = index(rows, "UART", "open-lead");
        String[] row = rows.get(at).split("\t", -1);
        String[] event = row[3].split(",", -1);
        event[field] = value;
        row[3] = String.join(",", event);
        rows.set(at, String.join("\t", row));
    }

    private static void changeObservation(List<String> rows, String kind, String step, int field, String value) {
        int at = index(rows, kind, step);
        String[] row = rows.get(at).split("\t", -1);
        row[field] = value;
        rows.set(at, String.join("\t", row));
    }

    private void rejects(String description, String expectedMessage, Consumer<List<String>> corrupt) {
        var rows = new ArrayList<>(original);
        corrupt.accept(rows);
        try {
            FixtureAcceptance.verify(plan, rows);
        } catch (IllegalArgumentException e) {
            if (!e.getMessage().contains(expectedMessage)) {
                throw new AssertionError(description + " rejected for unexpected reason: " + e.getMessage(), e);
            }
            rejected++;
            System.out.println("REJECTED " + description + " -> " + e.getMessage());
            return;
        }
        throw new AssertionError(description + " escaped detection");
    }

    private void run() {
        var baseline = FixtureAcceptance.verify(plan, original);
        if (baseline.steps() != 9 || baseline.events() != 6) throw new AssertionError("wrong baseline counts");
        rejects("missing transition", "open-lead: expected UART", rows -> rows.remove(index(rows, "UART", "open-lead")));
        rejects("double transition", "open-lead: expected END", rows -> {
            int at = index(rows, "UART", "open-lead");
            rows.add(at, rows.get(at));
        });
        rejects("chatter reported as refill", "brief-refill: expected END", rows ->
            rows.add(index(rows, "END", "brief-refill"), "UART\tbrief-refill\t350\tLEVEL,1,2,348,refill,341\t-"));
        rejects("wrong sequence", "open-lead: sequence mismatch", rows -> changeEvent(rows, 2, "9"));
        rejects("wrong state", "open-lead: state short", rows -> changeEvent(rows, 4, "short"));
        rejects("ADC outside tolerance", "open-lead ADC: outside", rows -> changeEvent(rows, 5, "800"));
        rejects("early event", "open-lead: firmware event outside", rows -> changeEvent(rows, 3, "1100"));
        rejects("late UART arrival", "open-lead: UART arrival outside", rows ->
            changeObservation(rows, "UART", "open-lead", 2, "1390"));
        rejects("clock disagreement", "open-lead: UART and firmware clocks disagree", rows ->
            changeObservation(rows, "UART", "open-lead", 2, "1358"));
        rejects("recovery LED stuck high", "recovery: LED HIGH", rows ->
            changeObservation(rows, "END", "recovery", 3, "HIGH"));
        rejects("shortened dwell", "brief-refill: wrong stimulus duration", rows ->
            changeObservation(rows, "END", "brief-refill", 2, "390"));
        rejects("wrong applied voltage", "brief-refill: applied 2500 mV", rows ->
            changeObservation(rows, "END", "brief-refill", 4, "2500"));
        rejects("trailing observation", "unexpected trailing observation", rows -> rows.add(rows.get(rows.size() - 1)));
        System.out.printf("PASS: good capture accepted, %d corrupted captures rejected%n", rejected);
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("usage: FixtureAcceptanceTest PLAN.tsv CAPTURE.tsv");
        var planRows = Files.readAllLines(Path.of(args[0]));
        var capture = Files.readAllLines(Path.of(args[1]));
        new FixtureAcceptanceTest(FixtureAcceptance.readPlan(planRows), capture).run();
        var changedPlan = planRows.stream().map(row -> row.replace("brief-refill\t1667\t", "brief-refill\t2500\t")).toList();
        try {
            FixtureAcceptance.verify(FixtureAcceptance.readPlan(changedPlan), capture);
        } catch (IllegalArgumentException e) {
            if (!e.getMessage().contains("brief-refill: applied 1667 mV, expected 2500 mV")) throw e;
            System.out.println("PASS: stale capture rejected after plan voltage change");
            return;
        }
        throw new AssertionError("changed plan incorrectly accepted old capture");
    }
}
