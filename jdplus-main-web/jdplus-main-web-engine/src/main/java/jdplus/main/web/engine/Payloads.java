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
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.function.IntToDoubleFunction;
import java.util.stream.IntStream;
import jdplus.sa.base.api.ComponentDescriptor;
import jdplus.sa.base.api.SaDictionaries;
import jdplus.sa.desktop.plugin.processing.BenchmarkingUI;
import jdplus.sa.desktop.plugin.processing.SiRatioUI;
import jdplus.sa.desktop.plugin.ui.WienerKolmogorovUcarimaEstimators;
import jdplus.sa.desktop.plugin.ui.WkFinalEstimatorsUI;
import jdplus.sa.desktop.plugin.ui.WkInformation;
import jdplus.toolkit.base.api.data.DoubleSeq;
import jdplus.toolkit.base.api.dictionaries.Dictionary;
import jdplus.toolkit.base.api.information.BasicInformationExtractor;
import jdplus.toolkit.base.api.information.Explorable;
import jdplus.toolkit.base.api.modelling.SeriesInfo;
import jdplus.toolkit.base.api.processing.ProcDocument;
import jdplus.toolkit.base.api.stats.AutoCovariances;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsDomain;
import jdplus.toolkit.base.api.timeseries.TsFactory;
import jdplus.toolkit.base.api.timeseries.TsInformationType;
import jdplus.toolkit.base.api.timeseries.TsPeriod;
import jdplus.toolkit.base.api.timeseries.regression.ITsVariable;
import jdplus.toolkit.base.api.timeseries.regression.RegressionItem;
import jdplus.toolkit.base.api.timeseries.regression.Variable;
import jdplus.toolkit.base.core.arima.ArimaModel;
import jdplus.toolkit.base.core.arima.IArimaModel;
import jdplus.toolkit.base.core.data.analysis.AutoRegressiveSpectrum;
import jdplus.toolkit.base.core.data.analysis.Periodogram;
import jdplus.toolkit.base.core.math.functions.IFunction;
import jdplus.toolkit.base.core.math.functions.IFunctionPoint;
import jdplus.toolkit.base.core.math.matrices.FastMatrix;
import jdplus.toolkit.base.core.modelling.regression.Regression;
import jdplus.toolkit.base.core.regsarima.regular.RegSarimaModel;
import jdplus.toolkit.base.core.sarima.SarimaModel;
import jdplus.toolkit.base.core.stats.DescriptiveStatistics;
import jdplus.toolkit.base.core.timeseries.simplets.analysis.DiagnosticInfo;
import jdplus.toolkit.base.core.timeseries.simplets.analysis.RevisionHistory;
import jdplus.toolkit.base.core.ucarima.UcarimaModel;
import jdplus.toolkit.desktop.plugin.TsDynamicProvider;
import jdplus.toolkit.desktop.plugin.html.HtmlElement;
import jdplus.toolkit.desktop.plugin.html.HtmlElements;
import jdplus.toolkit.desktop.plugin.html.HtmlHeader;
import jdplus.toolkit.desktop.plugin.html.HtmlUtil;
import jdplus.toolkit.desktop.plugin.html.modelling.HtmlArima;
import jdplus.toolkit.desktop.plugin.html.modelling.HtmlSarimaPolynomials;
import jdplus.toolkit.desktop.plugin.html.stats.HtmlDescriptiveStatistics;
import jdplus.toolkit.desktop.plugin.html.stats.HtmlTsDataDifferenceDocument;
import jdplus.toolkit.desktop.plugin.ui.ContinuousDisplayDomain;
import jdplus.toolkit.desktop.plugin.ui.ContinuousInformationProvider;
import jdplus.toolkit.desktop.plugin.ui.DiscreteDisplayDomain;
import jdplus.toolkit.desktop.plugin.ui.DiscreteInformationProvider;
import jdplus.toolkit.desktop.plugin.ui.ModelInformationProvider;
import jdplus.toolkit.desktop.plugin.ui.processing.ContextualChartUI;
import jdplus.toolkit.desktop.plugin.ui.processing.ContextualIds;
import jdplus.toolkit.desktop.plugin.ui.processing.GenericChartUI;
import jdplus.toolkit.desktop.plugin.ui.processing.GenericTableUI;
import jdplus.toolkit.desktop.plugin.ui.processing.ItemUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.EstimationUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.ResidualsDistUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.RevisionHistoryUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.SlidingSpansUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.SpectrumUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.StabilityUI;
import jdplus.toolkit.desktop.plugin.ui.processing.stats.SurfacePlotterUI;
import jdplus.tramoseats.base.core.seats.SeatsResults;
import jdplus.tramoseats.base.core.tramoseats.TramoSeatsDocument;
import jdplus.tramoseats.base.core.tramoseats.TramoSeatsResults;
import jdplus.tramoseats.desktop.plugin.html.HtmlTramoSeatsSummary;
import jdplus.x13.base.api.x11.X11Dictionaries;
import jdplus.x13.base.core.x11.X11Results;
import jdplus.x13.base.core.x13.X13Document;
import jdplus.x13.base.core.x13.X13Results;
import jdplus.x13.desktop.plugin.html.HtmlX13Summary;
import org.jspecify.annotations.Nullable;

/**
 * Translates the information extracted by the view factories of the desktop application into data structures that
 * can be displayed by the web client. The numbers are computed in the same way as in the Swing components.
 */
@lombok.experimental.UtilityClass
class Payloads {

    private static final int SPECTRUM_POINTS = 300;
    private static final int SURFACE_POINTS = 40;

    static Map<String, Object> of(ProcDocument<?, ?, ?> document, ItemUI<?> ui, @Nullable Object info) {
        return switch (info) {
            case null -> message("No information for this item");
            case HtmlElement html -> html(html);
            case ContextualIds<?> ids ->
                series(ui instanceof ContextualChartUI ? "chart" : "table", ids.makeAllTs(true));
            case Ts ts -> series("table", List.of(ts));
            case TsData data when ui instanceof ResidualsDistUI -> distribution(data);
            case TsData data -> residuals(data);
            case TsData[] data when ui instanceof SiRatioUI -> siRatio(data);
            case EstimationUI.Information estimation -> estimation(estimation);
            case SpectrumUI.Information spectrum ->
                spectrum(
                        spectrum.getSeries(),
                        spectrum.getDifferencingOrder(),
                        spectrum.getDifferencingLag(),
                        spectrum.isLog(),
                        spectrum.isMean(),
                        spectrum.isWhiteNoise());
            case SlidingSpansUI.Information<?> spans -> slidingSpans(spans);
            case RevisionHistoryUI.Information revisions -> revisions(revisions);
            case StabilityUI.Information stability -> stability(stability);
            case BenchmarkingUI.Input benchmarking -> benchmarking(benchmarking);
            case SurfacePlotterUI.Functions functions -> surface(functions);
            case WkInformation wk -> components(wk, ui instanceof WkFinalEstimatorsUI);
            case RegSarimaModel model -> regressors(model);
            case Map<?, ?> models -> arima(models);
            case ProcDocument<?, ?, ?> doc -> document(doc, ui);
            default ->
                throw new UnsupportedOperationException(
                        "Unsupported view: " + info.getClass().getName());
        };
    }

    static Map<String, Object> message(String text) {
        return typed("message", "text", text);
    }

    static Map<String, Object> html(HtmlElement element) {
        return typed("html", "html", HtmlUtil.toString(element));
    }

    static Map<String, Object> series(String type, Collection<Ts> items) {
        return typed(
                type,
                "series",
                items.stream()
                        .map(ts -> series(ts.getName(), ts.getData(), ts.getMeta()))
                        .toList());
    }

    static Map<String, Object> series(String name, TsData data) {
        return series(name, data, Map.of());
    }

    private static Map<String, Object> series(String name, TsData data, Map<String, String> meta) {
        Map<String, Object> result = new LinkedHashMap<>();
        TsPeriod start = data.getStart();
        result.put("name", name);
        result.put("freq", data.getAnnualFrequency());
        result.put("year", start.year());
        result.put("pos", start.annualPosition());
        if (meta.containsKey(Ts.BEG)) {
            result.put(
                    "beg",
                    TsPeriod.of(start.getUnit(), java.time.LocalDate.parse(meta.get(Ts.BEG)))
                                    .getId()
                            - start.getId());
        }
        if (meta.containsKey(Ts.END)) {
            result.put(
                    "end",
                    TsPeriod.of(start.getUnit(), java.time.LocalDate.parse(meta.get(Ts.END)))
                                    .getId()
                            - start.getId());
        }
        result.put("values", data.getValues());
        return result;
    }

    private static Map<String, Object> document(ProcDocument<?, ?, ?> document, ItemUI<?> ui) {
        if (ui instanceof GenericTableUI<?> table) {
            return series("table", dynamicSeries(document, List.of(table.getIds()), table.isFullNames()));
        }
        if (ui instanceof GenericChartUI<?> chart) {
            return series("chart", dynamicSeries(document, chart.getNames_(), chart.isFull_()));
        }
        return switch (document) {
            case X13Document doc -> x13Summary(doc);
            case TramoSeatsDocument doc -> tramoSeatsSummary(doc);
            default ->
                throw new UnsupportedOperationException(
                        "Unsupported view: " + ui.getClass().getName());
        };
    }

    private static Map<String, Object> x13Summary(X13Document doc) {
        X13Results results = doc.getResult();
        Map<String, Object> result = html(new HtmlX13Summary(doc.getInput().getName(), results));
        result.put("type", "summary");
        if (results.getPreprocessing() == null) {
            result.put(
                    "series",
                    overview(
                            doc,
                            false,
                            Dictionary.concatenate(SaDictionaries.DECOMPOSITION, X11Dictionaries.B1),
                            Dictionary.concatenate(SaDictionaries.DECOMPOSITION, X11Dictionaries.D11),
                            Dictionary.concatenate(SaDictionaries.DECOMPOSITION, X11Dictionaries.D12)));
        } else {
            result.put("series", overview(doc, true, SaDictionaries.Y, SaDictionaries.SA, SaDictionaries.T));
        }
        X11Results x11 = results.getDecomposition();
        if (x11 != null) {
            TsDomain domain = x11.getActualDomain();
            result.put("si", siRatio(new TsData[] {
                TsData.fitToDomain(x11.getD10(), domain), TsData.fitToDomain(x11.getD8(), domain)
            }));
        }
        return result;
    }

    private static Map<String, Object> tramoSeatsSummary(TramoSeatsDocument doc) {
        TramoSeatsResults results = doc.getResult();
        SeatsResults seats = results.getDecomposition();
        UcarimaModel ucm = seats == null ? null : seats.getUcarimaModel();
        Map<String, Object> result = html(new HtmlTramoSeatsSummary(
                doc.getInput().getName(),
                results,
                ucm == null ? null : componentNames(ucm),
                ucm == null ? null : components(ucm)));
        result.put("type", "summary");
        result.put("series", overview(doc, true, SaDictionaries.Y, SaDictionaries.SA, SaDictionaries.T));
        TsData seasonal = results.getData(
                Dictionary.concatenate(SaDictionaries.DECOMPOSITION, SaDictionaries.S_CMP), TsData.class);
        TsData irregular = results.getData(
                Dictionary.concatenate(SaDictionaries.DECOMPOSITION, SaDictionaries.I_CMP), TsData.class);
        if (seats != null && seasonal != null && irregular != null) {
            TsData si = results.getFinals().getMode().isMultiplicative()
                    ? TsData.multiply(seasonal, irregular)
                    : TsData.add(seasonal, irregular);
            result.put("si", siRatio(new TsData[] {seasonal, si}));
        }
        return result;
    }

    // same components as in the summary of the desktop application
    private static final ComponentDescriptor[] COMPONENTS = {
        new ComponentDescriptor("sa", 1, false, true),
        new ComponentDescriptor("trend", 0, true, true),
        new ComponentDescriptor("seasonal", 1, true, false),
        new ComponentDescriptor("transitory", 2, true, false),
        new ComponentDescriptor("irregular", 3, true, false)
    };

    private static List<ComponentDescriptor> descriptors(UcarimaModel ucm) {
        List<ComponentDescriptor> result = new ArrayList<>(List.of(COMPONENTS).subList(0, ucm.getComponentsCount()));
        result.add(COMPONENTS[4]);
        return result;
    }

    private static String[] componentNames(UcarimaModel ucm) {
        return descriptors(ucm).stream().map(ComponentDescriptor::getName).toArray(String[]::new);
    }

    private static ArimaModel[] components(UcarimaModel ucm) {
        return descriptors(ucm).stream()
                .map(cmp ->
                        cmp.isSignal() ? ucm.getComponent(cmp.getComponent()) : ucm.getComplement(cmp.getComponent()))
                .toArray(ArimaModel[]::new);
    }

    private static List<Map<String, Object>> overview(
            ProcDocument<?, ?, ?> document, boolean extended, String y, String sa, String t) {
        List<Map<String, Object>> result = new ArrayList<>();
        String[][] items = {{"Series", y}, {"Seasonally adjusted", sa}, {"Trend", t}};
        for (String[] item : items) {
            TsDynamicProvider.CompositeTs.Builder id =
                    TsDynamicProvider.CompositeTs.builder().name(item[0]).now(item[1]);
            if (extended) {
                id.back(item[1] + SeriesInfo.B_SUFFIX).fore(item[1] + SeriesInfo.F_SUFFIX);
            }
            Ts ts = TsFactory.getDefault()
                    .makeTs(TsDynamicProvider.monikerOf(document, id.build().toString()), TsInformationType.All);
            if (!ts.getData().isEmpty()) {
                result.add(series(item[0], ts.getData(), ts.getMeta()));
            }
        }
        return result;
    }

    private static List<Ts> dynamicSeries(ProcDocument<?, ?, ?> document, List<String> ids, boolean fullNames) {
        List<Ts> result = new ArrayList<>();
        for (String id : ids) {
            Ts ts = TsFactory.getDefault().makeTs(TsDynamicProvider.monikerOf(document, id), TsInformationType.All);
            if (!fullNames) {
                int index = id.lastIndexOf(BasicInformationExtractor.SEP);
                if (index > 0) {
                    ts = ts.withName(id.substring(index + 1));
                }
            }
            if (!ts.getData().isEmpty()) {
                result.add(ts);
            }
        }
        return result;
    }

    private static Map<String, Object> siRatio(TsData[] data) {
        Map<String, Object> result = typed("si", "seasonal", series("Seasonal", data[0]));
        if (data.length > 1) {
            result.put("si", series("S-I", data[1]));
        }
        return result;
    }

    private static Map<String, Object> residuals(TsData data) {
        return typed("residuals", "series", List.of(series("Residuals", data)));
    }

    private static Map<String, Object> distribution(TsData data) {
        DoubleSeq values = data.getValues();
        int length = Math.max(8, data.getAnnualFrequency() * 3);
        IntToDoubleFunction fn = AutoCovariances.autoCorrelationFunction(values, 0);
        Map<String, Object> result = typed("distribution", "values", values);
        result.put("acf", IntStream.rangeClosed(1, length).mapToDouble(fn).toArray());
        result.put("pacf", AutoCovariances.partialAutoCorrelations(fn, length));
        result.put("bound", 2 / Math.sqrt(values.length()));
        return result;
    }

    private static Map<String, Object> estimation(EstimationUI.Information info) {
        if (info.getOriginal() == null) {
            return message("No information for this item");
        }
        Map<String, Object> result = typed(
                "estimation", "series", series("Series", TsData.concatenate(info.getOriginal(), info.getFcasts())));
        result.put("lower", series("Lower", info.getLfcasts()));
        result.put("upper", series("Upper", info.getUfcasts()));
        return result;
    }

    static Map<String, Object> spectrum(
            TsData series, int differencing, int lag, boolean log, boolean mean, boolean whiteNoise) {
        DoubleSeq values = series.getValues();
        int freq = series.getAnnualFrequency();
        if (DescriptiveStatistics.of(values).isConstant()) {
            return message("Constant series. No spectral analysis");
        }
        if (log) {
            values = values.log();
        }
        if (differencing > 0) {
            values = values.delta(lag, differencing);
        }
        if (freq > 0) {
            values = values.drop(values.length() % freq, 0);
        }
        if (mean) {
            double mu = values.averageWithMissing();
            values = values.fastOp(z -> z - mu);
        }
        double[] p = Periodogram.of(values).getP();
        double step = 2 * Math.PI / values.length();
        Map<String, Object> result = typed("spectrum", "freq", freq);
        result.put("whiteNoise", whiteNoise);
        result.put(
                "periodogram",
                xy(
                        "Periodogram",
                        IntStream.range(0, p.length).mapToDouble(i -> i * step).toArray(),
                        Arrays.stream(p).map(Math::log).toArray()));
        AutoRegressiveSpectrum ar = new AutoRegressiveSpectrum(AutoRegressiveSpectrum.Method.Ols);
        if (ar.process(values, Math.min(values.length() - 1, 30 * freq / 12))) {
            double[] x = IntStream.rangeClosed(0, SPECTRUM_POINTS)
                    .mapToDouble(i -> Math.PI * i / SPECTRUM_POINTS)
                    .toArray();
            result.put(
                    "autoregressive",
                    xy(
                            "Auto-regressive spectrum",
                            x,
                            Arrays.stream(x).map(ar::value).toArray()));
        }
        result.put("seasonal", seasonalFrequencies(freq));
        result.put("tradingDays", Periodogram.getTradingDaysFrequencies(freq));
        return result;
    }

    static Map<String, Object> tukey(int freq, double[] x, double[] y) {
        Map<String, Object> result = typed("spectrum", "freq", freq);
        result.put("tukey", xy("Tukey spectrum", x, y));
        result.put("seasonal", seasonalFrequencies(freq));
        result.put("tradingDays", Periodogram.getTradingDaysFrequencies(freq));
        return result;
    }

    static Map<String, Object> canovaHansen(double[] x, double[] y) {
        return typed("canovaHansen", "item", xy("Canova-Hansen", x, y));
    }

    private static double[] seasonalFrequencies(int freq) {
        return IntStream.rangeClosed(1, freq / 2)
                .mapToDouble(i -> i * 2 * Math.PI / freq)
                .toArray();
    }

    private static <I> Map<String, Object> slidingSpans(SlidingSpansUI.Information<I> info) {
        TsData data = info.getSlidingSpans().statistics(info.getDiag(), info.getExtractor());
        if (data == null || data.getValues().allMatch(Double::isNaN)) {
            return message("No information for this item");
        }
        DescriptiveStatistics stats = DescriptiveStatistics.of(data.getValues());
        double threshold = 0.03;
        if (!info.isMultiplicative()) {
            TsData reference = info.getExtractor().apply(info.getSlidingSpans().getReferenceInfo());
            if (reference != null) {
                DescriptiveStatistics referenceStats = DescriptiveStatistics.of(reference.getValues());
                threshold = Math.sqrt(referenceStats.getSumSquare() / referenceStats.getDataCount());
            }
        }
        double limit = threshold;
        Map<String, Object> result = typed("slidingSpans", "series", List.of(series(info.getInfo(), data)));
        result.put("threshold", limit);
        result.put("abnormal", data.getValues().count(x -> Math.abs(x) > limit));
        result.put("count", data.getValues().count(Double::isFinite));
        result.put("html", HtmlUtil.toString(new HtmlDescriptiveStatistics(stats, null, true)));
        return result;
    }

    private static Map<String, Object> revisions(RevisionHistoryUI.Information info) {
        RevisionHistory<Explorable> history = info.getRevisionHistory();
        TsData reference = history.referenceSeries(x -> x.getData(info.getInfo(), TsData.class));
        if (reference == null) {
            return message("No information for this item");
        }
        DiagnosticInfo diag = info.getDiag();
        TsDomain domain = reference.getDomain();
        int freq = domain.getAnnualFrequency(), n = domain.getLength();
        int first = Math.max(n - 4 * freq - 1, 5 * freq);
        if (first >= n - 1) {
            return message("The series is too short to compute the revisions history");
        }
        TsPeriod start = domain.get(first);
        double[] last = new double[n - first], initial = new double[n - first], revisions = new double[n - first - 1];
        Arrays.fill(initial, Double.NaN);
        for (int i = first; i < n; i++) {
            last[i - first] = diag.asTsDataFunction().apply(reference, i);
            if (i < n - 1) {
                TsPeriod period = domain.get(i);
                TsData ts = history.series(period, x -> x.getData(info.getInfo(), TsData.class));
                if (ts != null) {
                    initial[i - first] =
                            diag.asTsDataFunction().apply(ts, ts.getStart().until(period));
                }
                revisions[i - first] =
                        history.seriesRevision(period, diag, x -> x.getData(info.getInfo(), TsData.class));
            }
        }
        TsData revisionSeries = TsData.ofInternal(start, revisions);
        Map<String, Object> result =
                typed("revisions", "last", series("Last estimates", TsData.ofInternal(start, last)));
        result.put("initial", series("Initial estimates", TsData.ofInternal(start, initial)));
        result.put("revisions", series("Revisions", revisionSeries));
        result.put(
                "html",
                HtmlUtil.toString(new HtmlDescriptiveStatistics(
                        DescriptiveStatistics.of(revisionSeries.getValues()), null, true)));
        return result;
    }

    private static Map<String, Object> stability(StabilityUI.Information info) {
        List<Map<String, Object>> items = new ArrayList<>();
        for (String id : info.getIds()) {
            Map<TsDomain, Double> values = info.getMovingProcessing().movingInfo(x -> {
                RegressionItem item = x.getData(id, RegressionItem.class);
                return item == null ? Double.NaN : item.getCoefficient();
            });
            if (values != null && values.values().stream().anyMatch(Double::isFinite)) {
                Map<Long, Double> sorted = new TreeMap<>();
                Map<Long, String> labels = new TreeMap<>();
                values.forEach((domain, value) -> {
                    sorted.put(domain.getStartPeriod().getId(), value);
                    labels.put(
                            domain.getStartPeriod().getId(),
                            domain.getStartPeriod().display() + " – "
                                    + domain.getLastPeriod().display());
                });
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", id.substring(id.lastIndexOf(Dictionary.SEP) + 1));
                item.put("labels", labels.values());
                item.put("values", sorted.values());
                items.add(item);
            }
        }
        return items.isEmpty() ? message(info.getExceptionMessage()) : typed("stability", "items", items);
    }

    private static Map<String, Object> benchmarking(BenchmarkingUI.Input info) {
        TsData benchmarked = info.getBenchmarking().getBenchmarkedSa(),
                sa = info.getBenchmarking().getSa();
        TsData differences =
                info.isMul() ? TsData.divide(benchmarked, sa).fn(z -> z - 1) : TsData.subtract(benchmarked, sa);
        Map<String, Object> result =
                typed("benchmarking", "series", List.of(series("sa", sa), series("benchmarked-sa", benchmarked)));
        result.put("differences", series("Differences", differences));
        result.put("html", HtmlUtil.toString(new HtmlTsDataDifferenceDocument(benchmarked, sa, info.isMul())));
        return result;
    }

    private static Map<String, Object> surface(SurfacePlotterUI.Functions info) {
        IFunction function = info.function;
        IFunctionPoint max = info.maxFunction;
        double[] center = max.getParameters().toArray();
        if (center.length == 0) {
            return message("No information for this item");
        }
        int yIndex = center.length > 1 ? center.length - 1 : -1;
        double[] x = grid(center[0]), y = yIndex < 0 ? new double[] {0} : grid(center[yIndex]);
        List<double[]> z = new ArrayList<>();
        for (double yi : y) {
            double[] row = new double[x.length];
            for (int i = 0; i < x.length; i++) {
                double[] point = center.clone();
                point[0] = x[i];
                if (yIndex > 0) {
                    point[yIndex] = yi;
                }
                row[i] = evaluate(function, DoubleSeq.of(point));
            }
            z.add(row);
        }
        Map<String, Object> result = typed("surface", "x", x);
        result.put("y", y);
        result.put("z", z);
        result.put("xName", function.getDomain().getDescription(0));
        result.put("yName", yIndex < 0 ? "" : function.getDomain().getDescription(yIndex));
        result.put("point", new double[] {center[0], yIndex < 0 ? 0 : center[yIndex], max.getValue()});
        return result;
    }

    private static double[] grid(double center) {
        double low = Math.max(-0.99, center - 0.25), high = Math.min(0.99, center + 0.25);
        return IntStream.range(0, SURFACE_POINTS)
                .mapToDouble(i -> low + i * (high - low) / (SURFACE_POINTS - 1))
                .toArray();
    }

    private static double evaluate(IFunction function, DoubleSeq point) {
        try {
            return function.getDomain().checkBoundaries(point)
                    ? function.evaluate(point).getValue()
                    : Double.NaN;
        } catch (RuntimeException ex) {
            return Double.NaN;
        }
    }

    private static Map<String, Object> components(WkInformation info, boolean finals) {
        List<Map<String, Object>> tabs = new ArrayList<>();
        WienerKolmogorovUcarimaEstimators.EstimatorType type = finals
                ? WienerKolmogorovUcarimaEstimators.EstimatorType.Final
                : WienerKolmogorovUcarimaEstimators.EstimatorType.Component;
        tabs.add(continuous("Spectrum", wk(info, type, WienerKolmogorovUcarimaEstimators.SPECTRUM)));
        if (finals) {
            tabs.add(continuous("Squared gain", wk(info, type, WienerKolmogorovUcarimaEstimators.GAIN)));
            tabs.add(discrete("WK filters", wk(info, type, WienerKolmogorovUcarimaEstimators.WKFILTER), -35, 35));
        }
        tabs.add(discrete(
                "ACGF (stationary)", wk(info, type, WienerKolmogorovUcarimaEstimators.AUTOCORRELATIONS), 1, 36));
        if (finals) {
            tabs.add(discrete("PsiE-weights", wk(info, type, WienerKolmogorovUcarimaEstimators.PSIEWEIGHTS), -35, 35));
        }
        return typed("functions", "tabs", tabs);
    }

    private static WienerKolmogorovUcarimaEstimators wk(
            WkInformation info, WienerKolmogorovUcarimaEstimators.EstimatorType type, String information) {
        WienerKolmogorovUcarimaEstimators result =
                new WienerKolmogorovUcarimaEstimators(info.getEstimators(), info.getDescriptors());
        result.setFrequency(info.getFrequency());
        result.setType(type);
        result.setInformation(information);
        return result;
    }

    private static Map<String, Object> continuous(String name, ContinuousInformationProvider provider) {
        ContinuousDisplayDomain domain = provider.getContinuousDisplayDomain(0, Math.PI, SPECTRUM_POINTS);
        double[] x = IntStream.range(0, domain.npoints).mapToDouble(domain::x).toArray();
        List<Map<String, Object>> items = new ArrayList<>();
        String[] components = provider.getComponents();
        for (int i = 0; i < components.length; i++) {
            if (provider.isDefined(i)) {
                items.add(xy(components[i], x, provider.getDataArray(i, domain)));
            }
        }
        return tab(name, "continuous", items);
    }

    private static Map<String, Object> discrete(
            String name, DiscreteInformationProvider provider, int lower, int upper) {
        DiscreteDisplayDomain domain = provider.getDiscreteDisplayDomain(lower, upper);
        List<Map<String, Object>> items = new ArrayList<>();
        String[] components = provider.getComponents();
        for (int i = 0; i < components.length; i++) {
            if (provider.isDefined(i)) {
                double[] y = provider.getDataArray(i, domain);
                items.add(xy(
                        components[i],
                        IntStream.range(0, y.length).mapToDouble(domain::x).toArray(),
                        y));
            }
        }
        return tab(name, "discrete", items);
    }

    private static Map<String, Object> tab(String name, String kind, List<Map<String, Object>> items) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("kind", kind);
        result.put("items", items);
        return result;
    }

    private static Map<String, Object> xy(String name, double[] x, double[] y) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", name);
        result.put("x", x);
        result.put("y", y);
        return result;
    }

    private static Map<String, Object> regressors(RegSarimaModel model) {
        TsDomain domain = model.getDescription().getSeries().getDomain();
        List<Map<String, Object>> items = new ArrayList<>();
        for (Variable<?> variable :
                Objects.requireNonNullElse(model.getDescription().getVariables(), new Variable[0])) {
            ITsVariable core = variable.getCore();
            FastMatrix matrix = Regression.matrix(domain, core);
            for (int j = 0; j < core.dim(); j++) {
                String name = core.dim() > 1 ? core.description(j, domain) : variable.getName();
                items.add(series(name, TsData.of(domain.getStartPeriod(), matrix.column(j))));
            }
        }
        return items.isEmpty() ? message("No regression variable") : typed("table", "series", items);
    }

    private static Map<String, Object> arima(Map<?, ?> source) {
        Map<String, IArimaModel> models = new LinkedHashMap<>();
        source.forEach((name, model) -> models.put((String) name, (IArimaModel) model));
        ModelInformationProvider spectrum = new ModelInformationProvider(models);
        spectrum.setFrequency(12);
        spectrum.setInformation(ModelInformationProvider.SPECTRUM);
        List<HtmlElement> elements = new ArrayList<>();
        models.forEach((name, model) -> {
            if (model instanceof SarimaModel sarima) {
                elements.add(new HtmlHeader(4, name + " " + sarima.orders(), true));
                elements.add(new HtmlSarimaPolynomials(sarima));
            } else {
                elements.add(new HtmlHeader(4, name, true));
                elements.add(new HtmlArima(model));
            }
        });
        Map<String, Object> result = typed("functions", "tabs", List.of(continuous("Spectrum", spectrum)));
        result.put("html", HtmlUtil.toString(new HtmlElements(elements.toArray(HtmlElement[]::new))));
        return result;
    }

    private static Map<String, Object> typed(String type, String key, Object value) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("type", type);
        result.put(key, value);
        return result;
    }
}
