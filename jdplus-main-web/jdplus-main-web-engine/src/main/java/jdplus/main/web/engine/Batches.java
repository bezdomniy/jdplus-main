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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import jdplus.sa.base.api.EstimationPolicyType;
import jdplus.sa.base.api.SaDefinition;
import jdplus.sa.base.api.SaEstimation;
import jdplus.sa.base.api.SaManager;
import jdplus.sa.base.api.SaProcessingFactory;
import jdplus.sa.base.api.SaSpecification;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.information.formatters.TableFormatter;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsDomain;
import jdplus.toolkit.base.api.timeseries.TsPeriod;
import jdplus.toolkit.base.api.timeseries.regression.ModellingContext;
import jdplus.toolkit.base.api.util.Table;
import org.jspecify.annotations.Nullable;

/**
 * Processing of one item of a multi-processing.
 */
@lombok.experimental.UtilityClass
class Batches {

    private static final Map<String, String[]> MATRIX = matrix();

    private static Map<String, String[]> matrix() {
        Map<String, String[]> result = new LinkedHashMap<>();
        result.put("Main results", new String[] {
            "regression.espan.n",
            "seasonal",
            "log",
            "regression.mean",
            "arima.p",
            "arima.d",
            "arima.q",
            "arima.bp",
            "arima.bd",
            "arima.bq",
            "likelihood.bicc",
            "residuals.ser"
        });
        result.put("Calendar", new String[] {
            "adjust",
            "regression.lp:2",
            "regression.td(1):2",
            "regression.td(2):2",
            "regression.td(3):2",
            "regression.td(4):2",
            "regression.td(5):2",
            "regression.td(6):2",
            "regression.td(7):2",
            "regression.easter:2"
        });
        result.put("Outliers", new String[] {
            "regression.out(1):2", "regression.out(2):2", "regression.out(3):2", "regression.out(4):2",
                    "regression.out(5):2",
            "regression.out(6):2", "regression.out(7):2", "regression.out(8):2", "regression.out(9):2",
                    "regression.out(10):2"
        });
        result.put("Arma", new String[] {
            "arima.phi(1):2", "arima.phi(2):2", "arima.phi(3):2", "arima.phi(4):2",
            "arima.theta(1):2", "arima.theta(2):2", "arima.theta(3):2", "arima.theta(4):2",
            "arima.bphi(1):2", "arima.btheta(1):2"
        });
        result.put("Tests", new String[] {
            "residuals.skewness:2", "residuals.kurtosis:2", "residuals.lb:2", "residuals.lb2:2", "residuals.seaslb:2"
        });
        return result;
    }

    /**
     * @param estimationSpec specification to use instead of the domain specification, except with a refresh policy
     * @param point fully identified model of the previous estimation, only used with a refresh policy
     * @param previousEnd end of the data of the previous estimation (excluded)
     */
    static Map<String, Object> process(
            Method method,
            SaSpecification domainSpec,
            @Nullable SaSpecification estimationSpec,
            @Nullable SaSpecification point,
            EstimationPolicyType policy,
            @Nullable TsPeriod previousEnd,
            Ts ts,
            List<?> outputs) {
        boolean refresh = point != null && policy != EstimationPolicyType.None;
        SaSpecification spec = refresh
                ? refresh(
                        domainSpec,
                        point,
                        policy,
                        frozenSpan(policy, previousEnd, ts.getData().getDomain()))
                : (estimationSpec == null ? domainSpec : estimationSpec);
        SaDefinition definition = SaDefinition.builder()
                .ts(ts)
                .domainSpec(domainSpec)
                .estimationSpec(spec)
                .policy(policy)
                .build();
        SaEstimation estimation = SaManager.process(definition, ModellingContext.getActiveContext(), false);
        Map<String, Object> result = new LinkedHashMap<>();
        boolean valid = estimation != null
                && estimation.getResults() != null
                && estimation.getResults().isValid();
        result.put("valid", valid);
        result.put("spec", domainSpec.display());
        if (refresh) {
            result.put("estimation", Workspaces.spec(method, spec, ts.getData().getDomain()));
        }
        if (!valid) {
            return result;
        }
        result.put("quality", estimation.getQuality().name());
        result.put("warnings", estimation.warnings());
        result.put(
                "diagnostics",
                estimation.getDiagnostics().stream()
                        .map(diag -> {
                            Map<String, Object> item = new LinkedHashMap<>();
                            item.put("category", diag.getCategory());
                            item.put("name", diag.getDiagnostic());
                            item.put("value", diag.getValue());
                            item.put("quality", diag.getQuality().name());
                            return item;
                        })
                        .toList());
        InformationSet pointInfo =
                method.write(estimation.getPointSpec(), ts.getData().getDomain());
        result.put("point", InformationSets.save(pointInfo));
        Map<String, Object> matrix = new LinkedHashMap<>();
        MATRIX.forEach((name, items) -> matrix.put(name, row(estimation, items)));
        result.put("matrix", matrix);
        List<Map<String, Object>> series = new ArrayList<>();
        for (Object id : outputs) {
            TsData data = estimation.getResults().getData((String) id, TsData.class);
            if (data != null) {
                series.add(Payloads.series((String) id, data));
            }
        }
        result.put("series", series);
        return result;
    }

    /**
     * Same as SaItem#refresh
     */
    private static @Nullable TsDomain frozenSpan(
            EstimationPolicyType policy, @Nullable TsPeriod previousEnd, TsDomain domain) {
        TsPeriod end = previousEnd == null ? domain.getEndPeriod() : previousEnd;
        return switch (policy) {
            case LastOutliers -> {
                int n = domain.getStartPeriod().until(end) - domain.getAnnualFrequency();
                yield n > 0 ? TsDomain.of(domain.getStartPeriod(), n) : null;
            }
            case Current -> {
                int n = end.until(domain.getEndPeriod());
                yield n > 0 ? TsDomain.of(end, n) : null;
            }
            default -> null;
        };
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static SaSpecification refresh(
            SaSpecification domainSpec, SaSpecification point, EstimationPolicyType policy, @Nullable TsDomain frozen) {
        for (SaProcessingFactory factory : SaManager.processors()) {
            if (factory.canHandle(domainSpec)) {
                return factory.refreshSpec(factory.decode(point), factory.decode(domainSpec), policy, frozen);
            }
        }
        throw new IllegalArgumentException("Unsupported specification");
    }

    private static List<String> row(SaEstimation estimation, String[] items) {
        Table<String> table = TableFormatter.formatProcResults(List.of(estimation.getResults()), List.of(items), true);
        List<String> result = new ArrayList<>();
        for (int i = 0; i < table.getColumnsCount(); i++) {
            result.add(table.get(0, i) == null ? "" : table.get(0, i));
        }
        return result;
    }
}
