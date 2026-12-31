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

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import jdplus.sa.base.api.DecompositionMode;
import jdplus.sa.base.api.benchmarking.SaBenchmarkingSpec;
import jdplus.toolkit.base.api.data.Parameter;
import jdplus.toolkit.base.api.data.ParameterType;
import jdplus.toolkit.base.api.information.Information;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.modelling.TransformationType;
import jdplus.toolkit.base.api.processing.AlgorithmDescriptor;
import jdplus.toolkit.base.api.timeseries.TimeSelector;
import jdplus.toolkit.base.api.timeseries.calendars.LengthOfPeriodType;
import jdplus.toolkit.base.api.timeseries.calendars.TradingDaysType;
import jdplus.tramoseats.base.api.seats.DecompositionSpec;
import jdplus.tramoseats.base.api.tramo.RegressionTestType;
import jdplus.x13.base.api.regarima.RegressionTestSpec;
import jdplus.x13.base.api.x11.BiasCorrection;
import jdplus.x13.base.api.x11.CalendarSigmaOption;
import jdplus.x13.base.api.x11.CrossValidationSeasonalFilterOptions;
import jdplus.x13.base.api.x11.CrossValidationTable;
import jdplus.x13.base.api.x11.SeasonalFilterOption;
import org.jspecify.annotations.Nullable;

/**
 * Generic edition of the specifications, through their serialization as information sets.
 */
@lombok.experimental.UtilityClass
class InformationSets {

    private static final String AUTOMDL = "automdl", ARIMA = "arima", ENABLED = "enabled";

    /**
     * Describes the content of a specification for the specification editor.
     */
    static List<Map<String, Object>> toItems(Method method, InformationSet source) {
        InformationSet modelling = modelling(method, source);
        InformationSet automdl = modelling.getSubSet(AUTOMDL);
        if (automdl != null && automdl.items().isEmpty()) {
            defaultAutoModel(method).forEach(automdl::set);
        }
        return toItems(method, "", source, modelling);
    }

    private static InformationSet modelling(Method method, InformationSet source) {
        return switch (method) {
            case X13 -> source.subSet("regarima");
            case TRAMOSEATS -> source.subSet("tramo");
            case TRAMO, REGARIMA -> source;
        };
    }

    private static Map<String, Object> defaultAutoModel(Method method) {
        Map<String, Object> result = new LinkedHashMap<>();
        switch (method) {
            case X13, REGARIMA -> {
                var spec = jdplus.x13.base.api.regarima.AutoModelSpec.DEFAULT_ENABLED;
                result.put("acceptdefault", spec.isAcceptDefault());
                result.put("mixed", spec.isMixed());
                result.put("balanced", spec.isBalanced());
                result.put("hr", spec.isHannanRissannen());
                result.put("ljungboxlimit", spec.getLjungBoxLimit());
                result.put("reducecv", spec.getPredcv());
                result.put("ub1", spec.getUb1());
                result.put("ub2", spec.getUb2());
                result.put("cancel", spec.getCancel());
                result.put("armalimit", spec.getArmaSignificance());
                result.put("ubfinal", spec.getUbfinal());
            }
            case TRAMOSEATS, TRAMO -> {
                var spec = jdplus.tramoseats.base.api.tramo.AutoModelSpec.DEFAULT_ENABLED;
                result.put("pcr", spec.getPcr());
                result.put("pc", spec.getPc());
                result.put("ub1", spec.getUb1());
                result.put("ub2", spec.getUb2());
                result.put("cancel", spec.getCancel());
                result.put("fal", spec.isAcceptDefault());
                result.put("compare", spec.isAmiCompare());
                result.put("tsig", spec.getTsig());
            }
        }
        return result;
    }

    private static List<Map<String, Object>> toItems(
            Method method, String prefix, InformationSet source, @Nullable InformationSet modelling) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Information<?> info : source.items()) {
            String path = prefix.isEmpty() ? info.getName() : InformationSet.concatenate(prefix, info.getName());
            Object value = info.getValue();
            if (value instanceof AlgorithmDescriptor) {
                continue;
            }
            if (value instanceof InformationSet child) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", info.getName());
                item.put("path", path);
                List<Map<String, Object>> items = toItems(method, path, child, modelling);
                if (info.getName().equals("tradingdays") || info.getName().equals("td")) {
                    addOptional(items, path, "holidays", "Calendar", child);
                    addOptional(items, path, "user", "String[]", child);
                }
                item.put("items", items);
                result.add(item);
            } else {
                result.add(leaf(method, info.getName(), path, value));
            }
        }
        if (source == modelling) {
            boolean auto = source.getSubSet(AUTOMDL) != null;
            Map<String, Object> toggle = leaf(
                    method,
                    ENABLED,
                    (prefix.isEmpty() ? "" : prefix + InformationSet.STRSEP)
                            + AUTOMDL
                            + InformationSet.STRSEP
                            + ENABLED,
                    auto);
            Map<String, Object> group = result.stream()
                    .filter(o -> o.get("name").equals(AUTOMDL))
                    .findFirst()
                    .orElse(null);
            if (group == null) {
                group = new LinkedHashMap<>();
                group.put("name", AUTOMDL);
                group.put("path", prefix.isEmpty() ? AUTOMDL : InformationSet.concatenate(prefix, AUTOMDL));
                group.put("items", new ArrayList<>());
                result.add(group);
            }
            List<Map<String, Object>> items = new ArrayList<>();
            items.add(toggle);
            ((List<?>) group.get("items")).forEach(o -> items.add(cast(o)));
            group.put("items", items);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Object o) {
        return (Map<String, Object>) o;
    }

    private static void addOptional(
            List<Map<String, Object>> items, String path, String name, String type, InformationSet parent) {
        if (parent.get(name) == null) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", name);
            item.put("path", InformationSet.concatenate(path, name));
            item.put("type", type);
            item.put("value", null);
            items.add(item);
        } else {
            items.stream().filter(o -> o.get("name").equals(name)).forEach(o -> o.put("type", type));
        }
    }

    private static Map<String, Object> leaf(Method method, String name, String path, Object value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("path", path);
        result.put("type", typeOf(value));
        result.put("value", toJson(value));
        Class<? extends Enum<?>> choices = choices(method, path);
        if (choices != null) {
            result.put(
                    "choices",
                    Arrays.stream(choices.getEnumConstants()).map(Enum::name).toList());
        }
        return result;
    }

    private static @Nullable Class<? extends Enum<?>> choices(Method method, String path) {
        boolean x13 = method == Method.X13 || method == Method.REGARIMA;
        String[] names = InformationSet.split(path);
        String key = names.length < 2 ? path : names[names.length - 2] + "." + names[names.length - 1];
        return switch (key) {
            case "transform.function" -> TransformationType.class;
            case "transform.adjust", "tradingdays.leapyear", "td.leapyear" -> LengthOfPeriodType.class;
            case "tradingdays.option", "td.option" -> TradingDaysType.class;
            case "tradingdays.mauto" -> jdplus.x13.base.api.regarima.TradingDaysSpec.AutoMethod.class;
            case "td.mauto" -> jdplus.tramoseats.base.api.tramo.TradingDaysSpec.AutoMethod.class;
            case "tradingdays.test" -> RegressionTestSpec.class;
            case "td.testtype" -> RegressionTestType.class;
            case "easter.type" ->
                x13
                        ? jdplus.x13.base.api.regarima.EasterSpec.Type.class
                        : jdplus.tramoseats.base.api.tramo.EasterSpec.Type.class;
            case "easter.test" -> x13 ? RegressionTestSpec.class : null;
            case "outlier.method" -> x13 ? jdplus.x13.base.api.regarima.OutlierSpec.Method.class : null;
            case "x11.mode" -> DecompositionMode.class;
            case "x11.seasonalma" -> SeasonalFilterOption.class;
            case "x11.calendarsigma" -> CalendarSigmaOption.class;
            case "x11.crossvalidationselectiontable" -> CrossValidationTable.class;
            case "x11.crossvalidationseasonalfilteroptions" -> CrossValidationSeasonalFilterOptions.class;
            case "x11.bias" -> BiasCorrection.class;
            case "seats.admiss" -> DecompositionSpec.ModelApproximationMode.class;
            case "seats.method" -> DecompositionSpec.ComponentsEstimationMethod.class;
            case "benchmarking.target" -> SaBenchmarkingSpec.Target.class;
            case "benchmarking.bias" -> SaBenchmarkingSpec.BiasCorrection.class;
            default -> null;
        };
    }

    /**
     * Lossless serialization, used to store the specifications in the workspaces.
     */
    static Map<String, Object> save(InformationSet source) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (Information<?> info : source.items()) {
            Object value = info.getValue();
            result.put(
                    info.getName(),
                    value instanceof InformationSet child ? save(child) : Arrays.asList(typeOf(value), toJson(value)));
        }
        return result;
    }

    static InformationSet load(Map<?, ?> source) {
        InformationSet result = new InformationSet();
        source.forEach((name, value) -> {
            if (value instanceof Map<?, ?> child) {
                result.set((String) name, load(child));
            } else {
                List<?> typed = (List<?>) value;
                result.set((String) name, fromJson((String) typed.get(0), typed.get(1)));
            }
        });
        return result;
    }

    private static String typeOf(Object value) {
        return value instanceof Enum<?> ? "String" : value.getClass().getSimpleName();
    }

    private static @Nullable Object toJson(Object value) {
        return switch (value) {
            case AlgorithmDescriptor desc -> List.of(desc.getFamily(), desc.getName(), desc.getVersion());
            case Parameter p -> toJson(p);
            case Parameter[] p -> Arrays.stream(p).map(InformationSets::toJson).toList();
            case TimeSelector selector -> toJson(selector);
            case Enum<?> e -> e.name();
            case LocalDate date -> date.toString();
            case LocalDateTime date -> date.toString();
            case String s -> s;
            case Number n -> n;
            case Boolean b -> b;
            case String[] array -> array;
            case double[] array -> array;
            case int[] array -> array;
            default ->
                throw new UnsupportedOperationException(
                        "Unsupported information: " + value.getClass().getName());
        };
    }

    private static Map<String, Object> toJson(@Nullable Parameter p) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put(
                "type", p == null ? ParameterType.Undefined.name() : p.getType().name());
        result.put("value", p == null ? 0 : p.getValue());
        return result;
    }

    private static Map<String, Object> toJson(TimeSelector selector) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", selector.getType().name());
        switch (selector.getType()) {
            case From -> result.put("d0", selector.getD0().toLocalDate().toString());
            case To -> result.put("d1", selector.getD1().toLocalDate().toString());
            case Between -> {
                result.put("d0", selector.getD0().toLocalDate().toString());
                result.put("d1", selector.getD1().toLocalDate().toString());
            }
            default -> {
                result.put("n0", selector.getN0());
                result.put("n1", selector.getN1());
            }
        }
        return result;
    }

    private static Object fromJson(String type, Object value) {
        return switch (type) {
            case "Integer" -> ((Number) value).intValue();
            case "Long" -> ((Number) value).longValue();
            case "Double" -> ((Number) value).doubleValue();
            case "Boolean", "String" -> value;
            case "String[]" -> ((List<?>) value).stream().map(String::valueOf).toArray(String[]::new);
            case "double[]" ->
                ((List<?>) value)
                        .stream().mapToDouble(o -> ((Number) o).doubleValue()).toArray();
            case "int[]" ->
                ((List<?>) value)
                        .stream().mapToInt(o -> ((Number) o).intValue()).toArray();
            case "LocalDate" -> LocalDate.parse((String) value);
            case "LocalDateTime" -> LocalDateTime.parse((String) value);
            case "Parameter" -> toParameter(value);
            case "Parameter[]" ->
                ((List<?>) value).stream().map(InformationSets::toParameter).toArray(Parameter[]::new);
            case "TimeSelector" -> toTimeSelector((Map<?, ?>) value);
            case "AlgorithmDescriptor" -> {
                List<?> names = (List<?>) value;
                yield new AlgorithmDescriptor((String) names.get(0), (String) names.get(1), (String) names.get(2));
            }
            default -> throw new UnsupportedOperationException("Unsupported information: " + type);
        };
    }

    private static Parameter toParameter(@Nullable Object value) {
        return switch (value) {
            case null -> Parameter.undefined();
            case Number n -> Parameter.fixed(n.doubleValue());
            case Map<?, ?> map ->
                Parameter.of(
                        ((Number) map.get("value")).doubleValue(), ParameterType.valueOf((String) map.get("type")));
            default -> throw new IllegalArgumentException("Invalid parameter");
        };
    }

    private static TimeSelector toTimeSelector(Map<?, ?> value) {
        return switch (TimeSelector.SelectionType.valueOf((String) value.get("type"))) {
            case None -> TimeSelector.none();
            case All -> TimeSelector.all();
            case From -> TimeSelector.from(date(value, "d0"));
            case To -> TimeSelector.to(date(value, "d1"));
            case Between -> TimeSelector.between(date(value, "d0"), date(value, "d1"));
            case First -> TimeSelector.first(integer(value, "n0"));
            case Last -> TimeSelector.last(integer(value, "n1"));
            case Excluding -> TimeSelector.excluding(integer(value, "n0"), integer(value, "n1"));
        };
    }

    private static LocalDateTime date(Map<?, ?> value, String key) {
        return LocalDate.parse((String) value.get(key)).atStartOfDay();
    }

    private static int integer(Map<?, ?> value, String key) {
        return value.get(key) instanceof Number n ? n.intValue() : 0;
    }

    /**
     * Modifies an item of a specification. A null value removes the item, which corresponds to its default value.
     */
    static void update(InformationSet target, String path, @Nullable Object value) {
        String[] names = InformationSet.split(path);
        InformationSet parent = target;
        for (int i = 0; i < names.length - 1; i++) {
            if (names[i].equals(AUTOMDL) && names[i + 1].equals(ENABLED)) {
                enableAutoModel(parent, Boolean.TRUE.equals(value));
                return;
            }
            parent = parent.subSet(names[i]);
        }
        String name = names[names.length - 1];
        Object previous = parent.get(name);
        if (value == null) {
            parent.remove(name);
        } else if (value instanceof Map<?, ?> map && !(previous instanceof TimeSelector) && !map.containsKey("value")) {
            parent.remove(name);
            InformationSet child = parent.subSet(name);
            map.forEach((key, item) -> {
                if (item != null) {
                    child.set((String) key, newValue((String) key, item));
                }
            });
        } else {
            parent.set(name, previous != null ? fromJson(typeOf(previous), value) : newValue(name, value));
        }
    }

    private static void enableAutoModel(InformationSet modelling, boolean enabled) {
        modelling.remove(AUTOMDL);
        modelling.remove(ARIMA);
        if (enabled) {
            modelling.subSet(AUTOMDL);
        } else {
            InformationSet arima = modelling.subSet(ARIMA);
            arima.set("d", 1);
            arima.set("bd", 1);
            arima.set("theta", Parameter.make(1));
            arima.set("btheta", Parameter.make(1));
        }
    }

    private static Object newValue(String name, Object value) {
        return switch (name) {
            case "lag", "period", "d", "bd" -> fromJson("Integer", value);
            case "coef", "mu" -> fromJson("Parameter", value);
            case "phi", "theta", "bphi", "btheta" -> fromJson("Parameter[]", value);
            default -> value instanceof List<?> ? fromJson("String[]", value) : value;
        };
    }
}
