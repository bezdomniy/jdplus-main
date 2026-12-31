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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import jdplus.sa.base.core.diagnostics.GenericSeasonalityTests;
import jdplus.sa.base.core.tests.CanovaHansen2;
import jdplus.sa.desktop.plugin.html.HtmlSeasonalityDiagnostics;
import jdplus.toolkit.base.api.data.DoubleSeq;
import jdplus.toolkit.base.api.processing.ProcessingLog;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.core.data.analysis.SmoothedPeriodogram;
import jdplus.toolkit.base.core.data.analysis.TukeyHanningTaper;
import jdplus.toolkit.base.core.data.analysis.WindowFunction;
import jdplus.toolkit.base.core.regsarima.regular.CheckLast;
import jdplus.toolkit.base.core.regsarima.regular.RegSarimaModel;
import jdplus.tramoseats.base.api.tramo.TramoSpec;
import jdplus.tramoseats.base.core.tramo.TramoKernel;
import jdplus.tramoseats.desktop.plugin.anomalydetection.AnomalyItem;
import jdplus.tramoseats.desktop.plugin.anomalydetection.OutlierEstimation;
import jdplus.tramoseats.desktop.plugin.anomalydetection.html.HtmlCheckLast;
import jdplus.tramoseats.desktop.plugin.anomalydetection.html.HtmlOutliers;

/**
 * Tools working on raw series, outside of any document.
 */
@lombok.experimental.UtilityClass
class Tools {

    private static final int CANOVA_HANSEN_POINTS = 200;

    static Map<String, Object> apply(String name, List<Ts> series, Map<?, ?> params) {
        TsData first = series.getFirst().getData();
        return switch (name) {
            case "spectrum" ->
                Payloads.spectrum(
                        last(first, params, 0),
                        integer(params, "diff", 1),
                        integer(params, "lag", 1),
                        bool(params, "log"),
                        true,
                        false);
            case "tukey" -> tukey(first, params);
            case "seasonality" -> seasonality(first, params);
            case "canovahansen" -> canovaHansen(first, params);
            case "differencing" ->
                Payloads.series("chart", List.of(Ts.of(series.getFirst().getName(), difference(first, params))));
            case "aggregation" ->
                Payloads.series(
                        "chart",
                        List.of(Ts.of(
                                "Total",
                                series.stream()
                                        .map(Ts::getData)
                                        .reduce(TsData::add)
                                        .orElseThrow())));
            case "outliers" -> outliers(series.getFirst(), params);
            case "checklast" -> checkLast(series.getFirst(), params);
            default -> throw new IllegalArgumentException("Unknown tool '" + name + "'");
        };
    }

    private static int integer(Map<?, ?> params, String key, int defaultValue) {
        return params.get(key) instanceof Number n ? n.intValue() : defaultValue;
    }

    private static boolean bool(Map<?, ?> params, String key) {
        return Boolean.TRUE.equals(params.get(key));
    }

    private static TsData last(TsData series, Map<?, ?> params, int extra) {
        int years = integer(params, "lastYears", 0);
        int drop = series.length() - years * series.getAnnualFrequency() - extra;
        return years > 0 && drop > 0 ? series.drop(drop, 0) : series;
    }

    private static TsData difference(TsData series, Map<?, ?> params) {
        TsData result = bool(params, "log") ? series.log() : series;
        int order = integer(params, "diff", 1);
        return order > 0 ? result.delta(integer(params, "lag", 1), order) : result;
    }

    private static Map<String, Object> seasonality(TsData series, Map<?, ?> params) {
        int order = integer(params, "diff", 1);
        TsData data = last(series, params, order);
        GenericSeasonalityTests tests = GenericSeasonalityTests.builder()
                .series(bool(params, "log") ? data.log() : data)
                .ndiff(order)
                .mean(order <= 1)
                .ncycles(0)
                .build();
        return Payloads.html(new HtmlSeasonalityDiagnostics(tests));
    }

    private static Map<String, Object> tukey(TsData series, Map<?, ?> params) {
        int freq = series.getAnnualFrequency();
        DoubleSeq values = difference(series, params).getValues();
        int max = integer(params, "lastYears", 12) * freq;
        if (max > 0 && values.length() > max) {
            values = values.drop(values.length() - max, 0);
        }
        int length = integer(params, "windowLength", 0);
        if (length <= 0 || length >= values.length() - 1) {
            length = defaultWindowLength(values.length(), freq);
        }
        if (length <= 0) {
            return Payloads.message("The series is too short");
        }
        double taper = params.get("taper") instanceof Number n ? n.doubleValue() : 0;
        DoubleSeq spectrum = SmoothedPeriodogram.builder()
                .data(values)
                .taper(taper == 0 ? null : new TukeyHanningTaper(taper))
                .windowFunction(
                        params.get("window") instanceof String window
                                ? WindowFunction.valueOf(window)
                                : WindowFunction.Tukey)
                .windowLength(length)
                .build()
                .spectrumValues();
        double step = 2 * Math.PI / length;
        return Payloads.tukey(
                freq,
                IntStream.range(0, spectrum.length()).mapToDouble(i -> i * step).toArray(),
                spectrum.toArray());
    }

    private static int defaultWindowLength(int n, int freq) {
        if (freq != 12) {
            return n >= 45 ? 44 : -1;
        }
        return n >= 120 ? 112 : n >= 80 ? 79 : -1;
    }

    private static Map<String, Object> canovaHansen(TsData series, Map<?, ?> params) {
        DoubleSeq values = bool(params, "log") ? series.getValues().log() : series.getValues();
        CanovaHansen2 test = CanovaHansen2.of(values)
                .trend(bool(params, "trend"))
                .lag1(!Boolean.FALSE.equals(params.get("lag1")))
                .windowFunction(WindowFunction.Bartlett)
                .truncationLag(integer(params, "truncationLag", 36));
        double min = 2, max = 1.5 * series.getAnnualFrequency(), step = (max - min) / (CANOVA_HANSEN_POINTS - 1);
        double[] x = IntStream.range(0, CANOVA_HANSEN_POINTS)
                .mapToDouble(i -> min + i * step)
                .toArray();
        return Payloads.canovaHansen(
                x,
                Arrays.stream(x)
                        .map(period -> test.periodicity(period).compute())
                        .toArray());
    }

    private static TramoKernel kernel(Map<?, ?> params) {
        return TramoKernel.of(
                params.get("spec") instanceof String spec ? TramoSpec.fromString(spec) : TramoSpec.TRfull, null);
    }

    private static Map<String, Object> outliers(Ts series, Map<?, ?> params) {
        RegSarimaModel model = kernel(params).process(series.getData(), ProcessingLog.dummy());
        if (model == null) {
            return Payloads.message("The series cannot be processed");
        }
        OutlierEstimation[] outliers = OutlierEstimation.of(model);
        Map<String, Object> result = Payloads.html(new HtmlOutliers(outliers));
        List<Map<String, Object>> items = new ArrayList<>();
        for (OutlierEstimation outlier : outliers) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("code", outlier.getCode());
            item.put("period", outlier.getPeriod().display());
            item.put("year", outlier.getPeriod().year());
            item.put("pos", outlier.getPeriod().annualPosition());
            item.put("value", outlier.getValue());
            item.put("tstat", outlier.getTstat());
            items.add(item);
        }
        result.put("outliers", items);
        return result;
    }

    private static Map<String, Object> checkLast(Ts series, Map<?, ?> params) {
        int count = integer(params, "count", 1);
        CheckLast check = new CheckLast(kernel(params), count);
        AnomalyItem item = new AnomalyItem(series.getName(), series.getData(), count);
        item.process(check);
        if (item.isNotProcessable() || item.isInvalid()) {
            return Payloads.message("The series cannot be processed");
        }
        Map<String, Object> result = Payloads.html(new HtmlCheckLast(item, check.getModel()));
        result.put("relative", item.getRelativeError());
        result.put("absolute", item.getAbsoluteError());
        return result;
    }
}
