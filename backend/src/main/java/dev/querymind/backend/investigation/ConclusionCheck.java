package dev.querymind.backend.investigation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.DateTimeException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import dev.querymind.backend.messages.Messages.Calculation;
import dev.querymind.backend.messages.Messages.Conclusion;
import dev.querymind.backend.messages.Messages.Evidence;
import dev.querymind.backend.messages.Messages.Figure;
import dev.querymind.backend.messages.Messages.FigureInput;
import dev.querymind.backend.messages.Messages.FigureRequest;
import dev.querymind.backend.messages.Messages.Finding;
import dev.querymind.backend.messages.Messages.Hypothesis;
import dev.querymind.backend.messages.Messages.Unit;
import dev.querymind.backend.messages.Messages.Verdict;

/**
 * Checks what the AI concluded, with ordinary code. Every figure is looked up in the stored result
 * and every calculation is done here.
 *
 * @param finding  the checked finding, or null if there are problems
 * @param problems what the AI must fix, in words it can act on
 */
record ConclusionCheck(Finding finding, List<String> problems) {

    private static final int MOST_FIGURES = 20;

    /** @param measured figures of the whole change, which every conclusion may use */
    static ConclusionCheck of(Hypothesis hypothesis, Conclusion conclusion, List<Evidence> evidence,
            Map<String, Figure> measured, Formatter format) {
        List<String> problems = new ArrayList<>();
        Map<String, Evidence> byId = new LinkedHashMap<>();
        evidence.stream().filter(Evidence::ok).forEach(e -> byId.put(e.id(), e));

        Map<String, Figure> figures = new LinkedHashMap<>(measured);
        List<Figure> own = new ArrayList<>();
        List<FigureRequest> requests = conclusion.figures() == null ? List.of() : conclusion.figures();
        for (FigureRequest request : requests.stream().limit(MOST_FIGURES).toList()) {
            if (request.name() == null || !request.name().matches("[a-z][a-z0-9_]{0,59}")
                    || figures.containsKey(request.name())) {
                problems.add("Give the figure \"" + request.name()
                        + "\" a new name made of small letters and _.");
                continue;
            }
            try {
                Figure figure = workOut(request, byId, figures, format);
                figures.put(figure.name(), figure);
                own.add(figure);
            } catch (IllegalArgumentException e) {
                problems.add("Figure " + request.name() + ": " + e.getMessage());
            }
        }
        if (requests.size() > MOST_FIGURES) {
            problems.add("Use at most " + MOST_FIGURES + " figures.");
        }

        Set<String> used = new LinkedHashSet<>();
        for (String id : conclusion.evidence() == null ? List.<String>of() : conclusion.evidence()) {
            if (byId.containsKey(id)) {
                used.add(id);
            } else {
                problems.add("There is no successful query named " + id + ".");
            }
        }
        own.forEach(f -> used.addAll(f.evidence()));
        if (conclusion.verdict() == null) {
            problems.add("Say whether it is supported, ruled out or not settled.");
        } else if (conclusion.verdict() != Verdict.NOT_SETTLED && own.isEmpty()) {
            problems.add("A claim needs at least one figure from a query result.");
        }
        ReportText text = ReportText.fill(conclusion.explanation(), figures);
        problems.addAll(text.problems());
        if (!problems.isEmpty()) {
            return new ConclusionCheck(null, problems);
        }
        // From here on the figure's name also says which finding it belongs to, such as h1.south_fall.
        List<Figure> named = own.stream().map(f -> new Figure(hypothesis.id() + "." + f.name(),
                f.label(), f.unit(), f.value(), f.shown(), f.how(), f.evidence())).toList();
        return new ConclusionCheck(new Finding(hypothesis, conclusion.verdict(), text.text(), named,
                List.copyOf(used), null), List.of());
    }

    private record Input(Object value, String how, List<String> evidence) {
    }

    private static Figure workOut(FigureRequest request, Map<String, Evidence> evidence,
            Map<String, Figure> figures, Formatter format) {
        if (request.inputs() == null || request.inputs().isEmpty() || request.calculation() == null
                || request.unit() == null || request.label() == null) {
            throw new IllegalArgumentException("it needs a label, a unit, a calculation and inputs.");
        }
        List<Input> inputs = request.inputs().stream().map(i -> look(i, evidence, figures)).toList();
        Set<String> sources = new LinkedHashSet<>();
        inputs.forEach(i -> sources.addAll(i.evidence()));

        if (request.unit() == Unit.TEXT || request.unit() == Unit.DATE) {
            if (request.calculation() != Calculation.CELL || inputs.size() != 1) {
                throw new IllegalArgumentException("text and dates can only be one cell.");
            }
            String value = inputs.getFirst().value().toString();
            try {
                return new Figure(request.name(), request.label(), request.unit(), value,
                        request.unit() == Unit.DATE ? Formatter.showDate(value) : value,
                        inputs.getFirst().how(), List.copyOf(sources));
            } catch (DateTimeException e) {
                throw new IllegalArgumentException("that cell isn't a date.");
            }
        }
        List<BigDecimal> n = inputs.stream().map(ConclusionCheck::number).toList();
        int needed = switch (request.calculation()) {
            case CELL -> 1;
            case SUM -> n.size();
            default -> 2;
        };
        if (n.size() != needed) {
            throw new IllegalArgumentException(request.calculation() + " needs " + needed + " input(s).");
        }
        BigDecimal value = switch (request.calculation()) {
            case CELL -> n.getFirst();
            case SUM -> n.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
            case DIFFERENCE -> n.get(0).subtract(n.get(1));
            case SHARE -> percent(n.get(0), n.get(1));
            case PERCENT_CHANGE -> percent(n.get(1).subtract(n.get(0)), n.get(0).abs());
        };
        boolean percent = request.calculation() == Calculation.SHARE
                || request.calculation() == Calculation.PERCENT_CHANGE;
        if (percent && request.unit() != Unit.PERCENT) {
            throw new IllegalArgumentException("its unit must be PERCENT.");
        }
        List<String> parts = inputs.stream().map(Input::how).toList();
        String how = switch (request.calculation()) {
            case CELL -> parts.getFirst();
            case SUM -> String.join(" plus ", parts);
            case DIFFERENCE -> String.join(" minus ", parts);
            case SHARE -> parts.get(0) + " as a percent of " + parts.get(1);
            case PERCENT_CHANGE -> "percent change from " + parts.get(0) + " to " + parts.get(1);
        };
        return new Figure(request.name(), request.label(), request.unit(), Formatter.plain(value),
                format.show(request.unit(), value), how, List.copyOf(sources));
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        if (whole.signum() == 0) {
            throw new IllegalArgumentException("it would divide by zero.");
        }
        return part.multiply(BigDecimal.valueOf(100)).divide(whole, MathContext.DECIMAL64);
    }

    private static BigDecimal number(Input input) {
        try {
            return Formatter.number(input.value());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("that input isn't a number.");
        }
    }

    private static Input look(FigureInput input, Map<String, Evidence> evidence,
            Map<String, Figure> figures) {
        if (input.figure() != null) {
            Figure figure = figures.get(input.figure());
            if (figure == null) {
                throw new IllegalArgumentException("there is no earlier figure named " + input.figure() + ".");
            }
            return new Input(figure.value(), figure.name(), figure.evidence());
        }
        Evidence e = evidence.get(input.evidence());
        if (e == null) {
            throw new IllegalArgumentException("there is no successful query named " + input.evidence() + ".");
        }
        int column = e.columns().indexOf(input.column());
        if (column < 0) {
            throw new IllegalArgumentException(e.id() + " has no column named " + input.column() + ".");
        }
        if (input.row() == null || input.row() < 0 || input.row() >= e.rows().size()) {
            throw new IllegalArgumentException(e.id() + " has no row " + input.row() + "; the first is 0.");
        }
        Object value = e.rows().get(input.row()).get(column);
        if (value == null || value.toString().isEmpty()) {
            throw new IllegalArgumentException("that cell is empty.");
        }
        return new Input(value, e.id() + " row " + (input.row() + 1) + " " + input.column(), List.of(e.id()));
    }
}
