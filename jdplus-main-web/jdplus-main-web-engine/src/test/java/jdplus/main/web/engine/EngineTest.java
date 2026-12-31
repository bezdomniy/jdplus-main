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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.withinPercentage;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

class EngineTest {

    private final Engine engine = new Engine();

    static Map<String, Object> sample() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", "PROD");
        result.put("freq", 12);
        result.put("year", 1967);
        result.put("pos", 0);
        result.put("values", SampleData.PROD);
        return result;
    }

    private Map<String, Object> call(Object... keyValues) {
        Map<String, Object> request = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            request.put((String) keyValues[i], keyValues[i + 1]);
        }
        return Json.parseObject(engine.handle(Json.write(request)));
    }

    private Map<String, Object> open(Method method, Object spec) {
        Map<String, Object> result = call("op", "open", "method", method.name(), "spec", spec, "series", sample());
        assertThat(result).doesNotContainKey("error").containsEntry("valid", true);
        return result;
    }

    private static String modelling(Method method) {
        return switch (method) {
            case X13 -> "regarima.";
            case TRAMOSEATS -> "tramo.";
            case TRAMO, REGARIMA -> "";
        };
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void allViewsAreSupported(Method method) {
        Map<String, Object> doc = open(method, method.specificationNames().getLast());
        assertThat((List<?>) doc.get("views"))
                .hasSizeGreaterThan(10)
                .allSatisfy(view -> assertThat(
                                call("op", "view", "doc", doc.get("doc"), "path", ((Map<?, ?>) view).get("path")))
                        .doesNotContainKey("error")
                        .containsKey("type"));
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void savedSpecificationGivesSameSpecification(Method method) {
        for (String name : method.specificationNames()) {
            Map<String, Object> spec = call("op", "specification", "method", method.name(), "spec", name);
            assertThat(spec).as(name).doesNotContainKey("error").containsEntry("name", name);
            // the name of a predefined specification may be lost, but not its content
            assertThat(call("op", "specification", "method", method.name(), "spec", spec.get("state")))
                    .as(name)
                    .containsEntry("state", spec.get("state"))
                    .containsEntry("items", spec.get("items"));
        }
    }

    @ParameterizedTest
    @EnumSource(Method.class)
    void specificationIsEditable(Method method) {
        String prefix = modelling(method);
        Object doc = open(method, method.specificationNames().getLast()).get("doc");
        assertThat(call("op", "process", "doc", doc, "changes", Map.of(prefix + "automdl.enabled", false)))
                .containsEntry("valid", true);

        Map<String, Object> changes = new LinkedHashMap<>();
        changes.put(prefix + "transform.function", "Log");
        changes.put(prefix + "arima.phi", Arrays.asList(null, null));
        changes.put(prefix + "arima.theta", List.of(-0.3));
        changes.put(
                prefix + "regression.outlier1",
                Map.of("type", "AO", "pos", "1980-01-01", "name", "AO (1980-01)", "coef", 0.05));
        changes.put(prefix + "estimate.span", Map.of("type", "From", "d0", "1970-01-01"));
        assertThat(call("op", "process", "doc", doc, "changes", changes)).containsEntry("valid", true);

        Map<?, ?> state = (Map<?, ?>) call("op", "spec", "doc", doc).get("state");
        if (!prefix.isEmpty()) {
            state = (Map<?, ?>) state.get(prefix.substring(0, prefix.length() - 1));
        }
        assertThat(((Map<?, ?>) state.get("transform")).get("function")).isEqualTo(List.of("String", "Log"));
        assertThat((List<?>) ((List<?>) ((Map<?, ?>) state.get("arima")).get("phi")).get(1))
                .hasSize(2);
        assertThat(((Map<?, ?>) ((Map<?, ?>) state.get("regression")).get("outlier1")).get("coef"))
                .isEqualTo(List.of("Parameter", Map.of("type", "Fixed", "value", 0.05)));
        assertThat(((Map<?, ?>) state.get("estimate")).get("span"))
                .isEqualTo(List.of("TimeSelector", Map.of("type", "From", "d0", "1970-01-01")));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "spectrum",
                "tukey",
                "seasonality",
                "canovahansen",
                "differencing",
                "aggregation",
                "outliers",
                "checklast"
            })
    void toolsAreSupported(String tool) {
        assertThat(call("op", "tool", "name", tool, "series", List.of(sample()), "params", Map.of("log", true)))
                .doesNotContainKey("error")
                .extractingByKey("type")
                .isNotEqualTo("message");
    }

    @ParameterizedTest
    @EnumSource(
            value = Method.class,
            names = {"X13", "TRAMOSEATS"})
    void batchItemCanBeRefreshed(Method method) {
        String spec = method.specificationNames().getLast();
        Map<String, Object> first = call(
                "op", "batch", "method", method.name(), "spec", spec, "series", sample(), "outputs", List.of("sa"));
        assertThat(first).containsEntry("valid", true).containsKeys("quality", "matrix", "point");

        Map<String, Object> refreshed = call(
                "op",
                "batch",
                "method",
                method.name(),
                "spec",
                spec,
                "series",
                sample(),
                "outputs",
                List.of("sa"),
                "point",
                first.get("point"),
                "policy",
                "Fixed");
        assertThat(refreshed).containsEntry("valid", true);
        double[] expected = values(first), actual = values(refreshed);
        assertThat(actual).hasSameSizeAs(expected);
        for (int i = 0; i < actual.length; i++) {
            assertThat(actual[i]).isCloseTo(expected[i], withinPercentage(0.01));
        }
    }

    private static double[] values(Map<String, Object> row) {
        Map<?, ?> series = (Map<?, ?>) ((List<?>) row.get("series")).getFirst();
        return ((List<?>) series.get("values"))
                .stream().mapToDouble(o -> (Double) o).toArray();
    }

    @Test
    void failuresAreReported() {
        assertThat(call("op", "view", "doc", "unknown", "path", List.of()))
                .containsEntry("error", "Unknown document 'unknown'");
        assertThat(Json.parseObject(engine.handle("{"))).containsKey("error");
    }

    @Test
    void jsonRoundTrip() {
        String text = "{\"a\":[1,2.5,null,true],\"b\":\"x\\\"\\n\"}";
        assertThat(Json.write(Json.parse(text))).isEqualTo(text);
        assertThat(Json.write(Double.NaN)).isEqualTo("null");
    }
}
