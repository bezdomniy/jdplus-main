/*
 * Copyright 2026 National Bank of Belgium
 *
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved
 * by the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 * https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 */
package jdplus.main.web.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import jdplus.toolkit.base.api.timeseries.StaticTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.ValidityPeriod;
import jdplus.toolkit.base.api.timeseries.calendars.Calendar;
import jdplus.toolkit.base.api.timeseries.calendars.CalendarDefinition;
import jdplus.toolkit.base.api.timeseries.calendars.ChainedCalendar;
import jdplus.toolkit.base.api.timeseries.calendars.CompositeCalendar;
import jdplus.toolkit.base.api.timeseries.calendars.DayEvent;
import jdplus.toolkit.base.api.timeseries.calendars.EasterRelatedDay;
import jdplus.toolkit.base.api.timeseries.calendars.FixedDay;
import jdplus.toolkit.base.api.timeseries.calendars.FixedWeekDay;
import jdplus.toolkit.base.api.timeseries.calendars.Holiday;
import jdplus.toolkit.base.api.timeseries.calendars.PrespecifiedHoliday;
import jdplus.toolkit.base.api.timeseries.calendars.SingleDate;
import jdplus.toolkit.base.api.timeseries.regression.ModellingContext;
import jdplus.toolkit.base.api.timeseries.regression.TsDataSuppliers;
import jdplus.toolkit.base.api.util.WeightedItem;
import org.jspecify.annotations.Nullable;

/**
 * Calendars and user-defined variables of the workspace.
 */
@lombok.experimental.UtilityClass
class Contexts {

    static ModellingContext parse(Map<String, Object> request) {
        ModellingContext result = new ModellingContext();
        if (request.get("calendars") instanceof Map<?, ?> calendars) {
            calendars.forEach((name, definition) ->
                    result.getCalendars().set((String) name, parseCalendar((Map<?, ?>) definition)));
        }
        if (request.get("variables") instanceof Map<?, ?> groups) {
            groups.forEach((group, items) -> {
                TsDataSuppliers suppliers = new TsDataSuppliers();
                ((Map<?, ?>) items).forEach((name, series) -> {
                    TsData data = Engine.parseTs(series).getData();
                    if (!data.isEmpty()) {
                        suppliers.set((String) name, new StaticTsDataSupplier(data));
                    }
                });
                result.getTsVariableManagers().set((String) group, suppliers);
            });
        }
        return result;
    }

    static CalendarDefinition parseCalendar(Map<?, ?> source) {
        if (source.get("chained") instanceof List<?> names) {
            return new ChainedCalendar(
                    (String) names.get(0), (String) names.get(1), LocalDate.parse((String) source.get("date")));
        }
        if (source.get("composite") instanceof List<?> items) {
            return new CompositeCalendar(items.stream()
                    .map(o -> (Map<?, ?>) o)
                    .map(o -> new WeightedItem<>((String) o.get("calendar"), ((Number) o.get("weight")).doubleValue()))
                    .<WeightedItem<String>>toArray(WeightedItem[]::new));
        }
        return new Calendar(
                ((List<?>) source.get("holidays"))
                        .stream().map(o -> parseHoliday((Map<?, ?>) o)).toArray(Holiday[]::new),
                !Boolean.FALSE.equals(source.get("mean")));
    }

    static Map<String, Object> toJson(CalendarDefinition source) {
        Map<String, Object> result = new LinkedHashMap<>();
        switch (source) {
            case Calendar o -> {
                result.put(
                        "holidays",
                        Arrays.stream(o.getHolidays()).map(Contexts::toJson).toList());
                if (!o.isMeanCorrection()) {
                    result.put("mean", false);
                }
            }
            case ChainedCalendar o -> {
                result.put("chained", List.of(o.getFirst(), o.getSecond()));
                result.put("date", o.getBreakDate().toString());
            }
            case CompositeCalendar o ->
                result.put(
                        "composite",
                        Arrays.stream(o.getCalendars())
                                .map(item -> Map.of("calendar", item.getItem(), "weight", item.getWeight()))
                                .toList());
            default -> throw new IllegalArgumentException("Unsupported calendar");
        }
        return result;
    }

    private static Map<String, Object> toJson(Holiday source) {
        Map<String, Object> result = new LinkedHashMap<>();
        switch (source) {
            case FixedDay o -> {
                result.put("type", "fixed");
                result.put("month", o.getMonth());
                result.put("day", o.getDay());
            }
            case EasterRelatedDay o -> {
                result.put("type", "easter");
                result.put("offset", o.getOffset());
                result.put("julian", o.isJulian());
            }
            case FixedWeekDay o -> {
                result.put("type", "weekday");
                result.put("month", o.getMonth());
                result.put("place", o.getPlace());
                result.put("weekday", o.getDayOfWeek().getValue());
            }
            case SingleDate o -> {
                result.put("type", "single");
                result.put("date", o.getDate().toString());
            }
            case PrespecifiedHoliday o -> {
                result.put("type", "event");
                result.put("event", o.getEvent().name());
                result.put("offset", o.getOffset());
                result.put("julian", o.isJulian());
            }
            default -> throw new IllegalArgumentException("Unsupported holiday " + source.display());
        }
        result.put("weight", source.getWeight());
        if (!LocalDate.MIN.equals(source.start())) {
            result.put("start", source.start().toString());
        }
        if (!LocalDate.MAX.equals(source.end())) {
            result.put("end", source.end().toString());
        }
        return result;
    }

    private static Holiday parseHoliday(Map<?, ?> source) {
        double weight = source.get("weight") instanceof Number n ? n.doubleValue() : 1;
        ValidityPeriod validity = ValidityPeriod.between(
                date(source.get("start"), LocalDate.MIN), date(source.get("end"), LocalDate.MAX));
        return switch ((String) source.get("type")) {
            case "fixed" -> new FixedDay(integer(source, "month"), integer(source, "day"), weight, validity);
            case "easter" ->
                Boolean.TRUE.equals(source.get("julian"))
                        ? EasterRelatedDay.julian(integer(source, "offset"), weight, validity)
                        : EasterRelatedDay.gregorian(integer(source, "offset"), weight, validity);
            case "weekday" ->
                new FixedWeekDay(
                        integer(source, "month"),
                        integer(source, "place"),
                        DayOfWeek.of(integer(source, "weekday")),
                        weight,
                        validity);
            case "event" ->
                PrespecifiedHoliday.builder()
                        .event(DayEvent.valueOf((String) source.get("event")))
                        .offset(integer(source, "offset"))
                        .julian(Boolean.TRUE.equals(source.get("julian")))
                        .weight(weight)
                        .validityPeriod(validity)
                        .build();
            case "single" -> new SingleDate(LocalDate.parse((String) source.get("date")), weight);
            default -> throw new IllegalArgumentException("Unknown holiday type '" + source.get("type") + "'");
        };
    }

    private static int integer(Map<?, ?> source, String key) {
        return ((Number) source.get(key)).intValue();
    }

    private static LocalDate date(@Nullable Object value, LocalDate defaultValue) {
        return value instanceof String text && !text.isEmpty() ? LocalDate.parse(text) : defaultValue;
    }
}
