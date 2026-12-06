import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Compares a stimulus plan with observations made outside the emulated firmware. */
public final class FixtureAcceptance {
    private static final String PLAN_HEADER =
        "step\tmillivolts\tduration_ms\tevent\tadc_min\tadc_max\tdelay_min_ms\tdelay_max_ms\tled";
    private static final String CAPTURE_HEADER = "kind\tstep\tboard_ms\tvalue\ta0_millivolts";
    private static final Set<String> STATES = Set.of("normal", "refill", "open", "short", "invalid");

    record Step(String id, int millivolts, int duration, String event, int adcMin, int adcMax,
                int delayMin, int delayMax, String led) {}
    record Result(int steps, int events) {}

    private static void require(boolean ok, String context, String message) {
        if (!ok) throw new IllegalArgumentException(context + ": " + message);
    }

    private static int number(String field, String context, int min, int max) {
        require(field.matches("[0-9]{1,9}"), context, "invalid integer " + field);
        int value = Integer.parseInt(field);
        require(value >= min && value <= max, context, "outside allowed range: " + field);
        return value;
    }

    static List<Step> readPlan(List<String> rows) {
        require(rows.size() > 1 && rows.get(0).equals(PLAN_HEADER), "plan", "expected header and steps");
        var steps = new ArrayList<Step>();
        var ids = new HashSet<String>();
        for (String row : rows.subList(1, rows.size())) {
            String[] f = row.split("\t", -1);
            require(f.length == 9, "plan", "expected nine columns");
            String id = f[0];
            require(id.matches("[a-z][a-z0-9-]*") && ids.add(id), "plan", "invalid or duplicate step " + id);
            int millivolts = number(f[1], id + " millivolts", 0, 5000);
            int duration = number(f[2], id + " duration", 1, 10000);
            String event = f[3];
            String led = f[8];
            require(led.equals("HIGH") || led.equals("LOW"), id, "unknown LED level");
            if (event.equals("none")) {
                require(f[4].equals("-") && f[5].equals("-") && f[6].equals("-") && f[7].equals("-"),
                        id, "quiet step must omit event limits");
                steps.add(new Step(id, millivolts, duration, event, 0, 0, 0, 0, led));
            } else {
                require(STATES.contains(event), id, "unknown expected event");
                int low = number(f[4], id + " adc_min", 0, 1023);
                int high = number(f[5], id + " adc_max", low, 1023);
                int early = number(f[6], id + " delay_min", 0, duration);
                int late = number(f[7], id + " delay_max", early, duration);
                steps.add(new Step(id, millivolts, duration, event, low, high, early, late, led));
            }
        }
        return List.copyOf(steps);
    }

    private static String[] observation(List<String> rows, int index, Step step, String kind) {
        require(index < rows.size(), step.id(), "missing " + kind);
        String[] fields = rows.get(index).split("\t", -1);
        require(fields.length == 5, step.id(), "malformed capture row");
        require(fields[0].equals(kind) && fields[1].equals(step.id()), step.id(),
                "expected " + kind + ", observed " + fields[0] + " for " + fields[1]);
        return fields;
    }

    private static void verifyEvent(String[] row, Step step, int sequence, int startMs) {
        String id = step.id();
        require(row[4].equals("-"), id, "unexpected A0 reading on UART row");
        int arrival = number(row[2], id + " receiver clock", 0, 999999999);
        String[] event = row[3].split(",", -1);
        require(event.length == 6 && event[0].equals("LEVEL") && event[1].equals("1"), id, "invalid UART record");
        require(number(event[2], id + " sequence", 1, 999999999) == sequence, id, "sequence mismatch");
        require(event[4].equals(step.event()), id, "state " + event[4] + ", expected " + step.event());
        number(event[5], id + " ADC", step.adcMin(), step.adcMax());
        int generated = number(event[3], id + " firmware clock", 0, 999999999);
        int earliest = startMs + step.delayMin();
        int latest = startMs + step.delayMax();
        require(generated >= earliest && generated <= latest, id, "firmware event outside qualification window");
        require(arrival >= earliest && arrival <= latest, id, "UART arrival outside qualification window");
        // Allow timer quantization and transmission time through the final newline at 115200 baud.
        require(arrival >= generated - 1 && arrival <= generated + 10, id, "UART and firmware clocks disagree");
    }

    static Result verify(List<Step> plan, List<String> capture) {
        require(!capture.isEmpty() && capture.get(0).equals(CAPTURE_HEADER), "capture", "invalid header");
        int cursor = 1;
        int events = 0;
        int startMs = 0;
        for (Step step : plan) {
            if (!step.event().equals("none")) {
                String[] record = observation(capture, cursor++, step, "UART");
                verifyEvent(record, step, ++events, startMs);
            }
            String[] end = observation(capture, cursor++, step, "END");
            int endMs = number(end[2], step.id() + " step end", 0, 999999999);
            require(Math.abs(endMs - startMs - step.duration()) <= 1, step.id(), "wrong stimulus duration");
            int applied = number(end[4], step.id() + " A0", 0, 5000);
            require(applied == step.millivolts(), step.id(), "applied " + applied + " mV, expected " + step.millivolts() + " mV");
            require(end[3].equals(step.led()), step.id(), "LED " + end[3] + ", expected " + step.led());
            startMs = endMs;
        }
        require(cursor == capture.size(), "capture", "unexpected trailing observation");
        return new Result(plan.size(), events);
    }

    public static void main(String[] args) {
        if (args.length != 2) {
            System.err.println("usage: FixtureAcceptance PLAN.tsv CAPTURE.tsv");
            System.exit(2);
        }
        try {
            var plan = readPlan(Files.readAllLines(Path.of(args[0])));
            var result = verify(plan, Files.readAllLines(Path.of(args[1])));
            System.out.printf("PASS: %d fixture steps, %d UART transitions%n", result.steps(), result.events());
        } catch (IllegalArgumentException | IOException e) {
            System.err.println("FAIL: " + e.getMessage());
            System.exit(1);
        }
    }
}
