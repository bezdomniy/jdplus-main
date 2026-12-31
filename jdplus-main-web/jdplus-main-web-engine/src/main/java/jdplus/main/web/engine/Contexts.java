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
import java.util.List;
import java.util.Map;
import jdplus.toolkit.base.api.timeseries.StaticTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.ValidityPeriod;
import jdplus.toolkit.base.api.timeseries.calendars.Calendar;
import jdplus.toolkit.base.api.timeseries.calendars.EasterRelatedDay;
import jdplus.toolkit.base.api.timeseries.calendars.FixedDay;
import jdplus.toolkit.base.api.timeseries.calendars.FixedWeekDay;
import jdplus.toolkit.base.api.timeseries.calendars.Holiday;
import jdplus.toolkit.base.api.timeseries.calendars.SingleDate;
import jdplus.toolkit.base.api.timeseries.regression.ModellingContext;
import jdplus.toolkit.base.api.timeseries.regression.TsDataSuppliers;
import org.jspecify.annotations.Nullable;

/**
 * Calendars and user-defined variables of the workspace.
 */
@lombok.experimental.UtilityClass
class Contexts {

    static ModellingContext parse(Map<String, Object> request) {
        ModellingContext result = new ModellingContext();
        if (request.get("calendars") instanceof Map<?, ?> calendars) {
            calendars.forEach((name, holidays) -> result.getCalendars()
                    .set(
                            (String) name,
                            new Calendar(((List<?>) holidays)
                                    .stream()
                                            .map(o -> parseHoliday((Map<?, ?>) o))
                                            .toArray(Holiday[]::new))));
        }
        if (request.get("variables") instanceof Map<?, ?> groups) {
            groups.forEach((group, items) -> {
                TsDataSuppliers suppliers = new TsDataSuppliers();
                ((Map<?, ?>) items)
                        .forEach((name, series) -> suppliers.set(
                                (String) name,
                                new StaticTsDataSupplier(Engine.parseTs(series).getData())));
                result.getTsVariableManagers().set((String) group, suppliers);
            });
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
