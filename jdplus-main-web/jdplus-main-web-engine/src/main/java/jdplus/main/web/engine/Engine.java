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
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import jdplus.sa.base.api.EstimationPolicyType;
import jdplus.sa.base.api.SaSpecification;
import jdplus.toolkit.base.api.information.Explorable;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.processing.ProcSpecification;
import jdplus.toolkit.base.api.timeseries.AbstractTsDocument;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsDomain;
import jdplus.toolkit.base.api.timeseries.TsPeriod;
import jdplus.toolkit.base.api.timeseries.TsUnit;
import jdplus.toolkit.base.api.timeseries.regression.ModellingContext;
import jdplus.toolkit.base.api.util.Id;
import jdplus.toolkit.desktop.plugin.TsDynamicProvider;
import jdplus.toolkit.desktop.plugin.ui.processing.IProcDocumentItemFactory;
import jdplus.toolkit.desktop.plugin.ui.processing.ProcDocumentItemFactory;
import org.jspecify.annotations.Nullable;

/**
 * Entry point of the web client: handles JSON requests on a set of opened documents.
 */
public final class Engine {

    private record OpenDocument(Method method, AbstractTsDocument<ProcSpecification, ?> document) {}

    private final Map<String, OpenDocument> documents = new HashMap<>();
    private final List<ProcDocumentItemFactory<?, ?>> factories = loadFactories();
    private int counter = 0;

    private static List<ProcDocumentItemFactory<?, ?>> loadFactories() {
        List<ProcDocumentItemFactory<?, ?>> result = new ArrayList<>();
        for (IProcDocumentItemFactory factory : ServiceLoader.load(IProcDocumentItemFactory.class)) {
            if (factory instanceof ProcDocumentItemFactory<?, ?> item) {
                result.add(item);
            }
        }
        result.sort(Comparator.comparingInt(IProcDocumentItemFactory::getPosition));
        return result;
    }

    /**
     * Handles a request. Never throws: a failure is reported in the "error" property of the response.
     *
     * @param request a JSON object whose "op" property identifies the operation
     * @return a JSON object
     */
    public String handle(String request) {
        try {
            return Json.write(dispatch(Json.parseObject(request)));
        } catch (Exception | LinkageError ex) {
            Map<String, Object> error = new LinkedHashMap<>();
            error.put(
                    "error",
                    ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName());
            error.put(
                    "trace",
                    Arrays.stream(ex.getStackTrace())
                            .limit(8)
                            .map(Object::toString)
                            .toList());
            return Json.write(error);
        }
    }

    private Object dispatch(Map<String, Object> request) {
        String op = (String) request.get("op");
        return switch (op) {
            case "methods" -> methods();
            case "open" -> open(request);
            case "process" -> process(request);
            case "spec" -> describeSpec(get(request));
            case "specification" -> specification(request);
            case "view" -> view(request);
            case "close" -> close(request);
            case "context" -> context(request);
            case "tool" ->
                Tools.apply((String) request.get("name"), parseAll(request.get("series")), object(request, "params"));
            case "batch" -> batch(request);
            case "output" -> output(request);
            case "dictionary" -> dictionary(request);
            case "workspace.index" -> Workspaces.readIndex((String) request.get("file"));
            case "workspace.read" ->
                Workspaces.read(
                        (String) request.get("family"), (String) request.get("name"), (String) request.get("file"));
            case "workspace.write" -> Workspaces.write(request);
            case "workspace.writeIndex" ->
                Workspaces.writeIndex((String) request.get("name"), (List<?>) request.get("items"));
            default -> throw new IllegalArgumentException("Unknown operation '" + op + "'");
        };
    }

    private static List<Map<String, Object>> methods() {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Method method : Method.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", method.name());
            item.put("label", method.label);
            item.put("specifications", method.specificationNames());
            result.add(item);
        }
        return result;
    }

    private Map<String, Object> open(Map<String, Object> request) {
        Method method = Method.valueOf((String) request.get("method"));
        OpenDocument item = new OpenDocument(method, method.newDocument());
        String id = "doc" + (++counter);
        documents.put(id, item);
        TsDynamicProvider.onDocumentOpened(item.document());
        return update(id, item, request);
    }

    private Map<String, Object> process(Map<String, Object> request) {
        return update((String) request.get("doc"), get(request), request);
    }

    private Map<String, Object> update(String id, OpenDocument item, Map<String, Object> request) {
        AbstractTsDocument<ProcSpecification, ?> document = item.document();
        ProcSpecification spec = document.getSpecification();
        Ts input = request.containsKey("series") ? parseTs(request.get("series")) : document.getInput();
        if (request.containsKey("spec")) {
            spec = parseSpec(item.method(), request.get("spec"), input.getData().getDomain());
        }
        document.set(change(item.method(), spec, request, input.getData().getDomain()), input);
        return describe(id, item);
    }

    private Map<String, Object> describe(String id, OpenDocument item) {
        AbstractTsDocument<ProcSpecification, ?> document = item.document();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("doc", id);
        result.put("method", item.method().name());
        result.put("spec", document.getSpecification().display());
        result.put("valid", document.getResult() != null && document.getResult().isValid());
        result.put(
                "views",
                factoriesOf(document).stream()
                        .map(factory -> {
                            Map<String, Object> view = new LinkedHashMap<>();
                            view.put("path", pathOf(factory.getItemId()));
                            view.put("async", factory.isAsync());
                            return view;
                        })
                        .toList());
        return result;
    }

    private static ProcSpecification change(
            Method method, ProcSpecification spec, Map<String, Object> request, @Nullable TsDomain domain) {
        Map<?, ?> changes = object(request, "changes");
        if (changes.isEmpty()) {
            return spec;
        }
        InformationSet info = method.write(spec, domain);
        changes.forEach((path, value) -> InformationSets.update(info, (String) path, value));
        return method.read(info, domain);
    }

    private static Map<String, Object> describeSpec(OpenDocument item) {
        return describeSpec(
                item.method(),
                item.document().getSpecification(),
                item.document().getInput().getData().getDomain());
    }

    private static Map<String, Object> specification(Map<String, Object> request) {
        Method method = Method.valueOf((String) request.get("method"));
        return describeSpec(method, change(method, parseSpec(method, request.get("spec"), null), request, null), null);
    }

    private static Map<String, Object> describeSpec(Method method, ProcSpecification spec, @Nullable TsDomain domain) {
        InformationSet info = method.write(spec, domain);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", spec.display());
        result.put("state", InformationSets.save(info));
        result.put("items", InformationSets.toItems(method, info));
        return result;
    }

    private Object view(Map<String, Object> request) {
        AbstractTsDocument<ProcSpecification, ?> document = get(request).document();
        Object path = request.get("path");
        return factoriesOf(document).stream()
                .filter(factory -> pathOf(factory.getItemId()).equals(path))
                .findFirst()
                .map(factory -> view(factory, document))
                .orElseThrow(() -> new IllegalArgumentException("Unknown view " + path));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Map<String, Object> view(
            ProcDocumentItemFactory factory, AbstractTsDocument<ProcSpecification, ?> document) {
        return Payloads.of(
                document, factory.getItemUI(), factory.getInformationExtractor().apply(document));
    }

    private Object close(Map<String, Object> request) {
        OpenDocument item = documents.remove((String) request.get("doc"));
        if (item != null) {
            TsDynamicProvider.onDocumentClosing(item.document());
        }
        return Map.of();
    }

    private Object context(Map<String, Object> request) {
        ModellingContext.setActiveContext(Contexts.parse(request));
        return Map.of();
    }

    private static Map<String, Object> batch(Map<String, Object> request) {
        Method method = Method.valueOf((String) request.get("method"));
        Ts ts = parseTs(request.get("series"));
        SaSpecification spec = (SaSpecification)
                parseSpec(method, request.get("spec"), ts.getData().getDomain());
        SaSpecification point = request.get("point") == null
                ? null
                : (SaSpecification)
                        parseSpec(method, request.get("point"), ts.getData().getDomain());
        SaSpecification estimation = request.get("estimation") == null
                ? null
                : (SaSpecification) parseSpec(
                        method, request.get("estimation"), ts.getData().getDomain());
        EstimationPolicyType policy = request.get("policy") instanceof String name
                ? EstimationPolicyType.valueOf(name)
                : EstimationPolicyType.None;
        TsPeriod previousEnd = request.get("previousEnd") instanceof Number n
                ? ts.getData()
                        .getStart()
                        .plus(n.intValue() - Workspaces.index(ts.getData().getStart()))
                : null;
        return Batches.process(
                method,
                spec,
                estimation,
                point,
                policy,
                previousEnd,
                ts,
                request.get("outputs") instanceof List<?> outputs ? outputs : List.of());
    }

    private Object dictionary(Map<String, Object> request) {
        return ((Explorable) get(request).document().getResult())
                .getDictionary().entrySet().stream()
                        .filter(entry -> entry.getValue() == TsData.class)
                        .map(Map.Entry::getKey)
                        .toList();
    }

    private Object output(Map<String, Object> request) {
        Explorable results = (Explorable) get(request).document().getResult();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object id : (List<?>) request.get("items")) {
            TsData data = results.getData((String) id, TsData.class);
            if (data != null) {
                result.add(Payloads.series((String) id, data));
            }
        }
        return result;
    }

    private List<ProcDocumentItemFactory<?, ?>> factoriesOf(AbstractTsDocument<?, ?> document) {
        return factories.stream()
                .filter(factory -> factory.getDocumentType().isInstance(document))
                .toList();
    }

    private static List<String> pathOf(Id id) {
        return Arrays.asList(id.toArray());
    }

    private OpenDocument get(Map<String, Object> request) {
        OpenDocument result = documents.get((String) request.get("doc"));
        if (result == null) {
            throw new IllegalArgumentException("Unknown document '" + request.get("doc") + "'");
        }
        return result;
    }

    /**
     * @param source name of a default specification or saved state
     */
    static ProcSpecification parseSpec(Method method, @Nullable Object source, @Nullable TsDomain domain) {
        return source instanceof Map<?, ?> state
                ? method.read(InformationSets.load(state), domain)
                : method.specification((String) source);
    }

    private static Map<?, ?> object(Map<String, Object> request, String key) {
        return request.get(key) instanceof Map<?, ?> map ? map : Map.of();
    }

    private static List<Ts> parseAll(@Nullable Object source) {
        return source instanceof List<?> list
                ? list.stream().map(Engine::parseTs).toList()
                : List.of(parseTs(source));
    }

    static Ts parseTs(@Nullable Object source) {
        if (!(source instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("Missing series");
        }
        int freq = ((Number) map.get("freq")).intValue(),
                year = ((Number) map.get("year")).intValue(),
                pos = ((Number) map.get("pos")).intValue();
        double[] values = ((List<?>) map.get("values"))
                .stream()
                        .mapToDouble(o -> o == null ? Double.NaN : ((Number) o).doubleValue())
                        .toArray();
        TsPeriod start = TsPeriod.of(TsUnit.ofAnnualFrequency(freq), java.time.LocalDate.of(year, 1, 1))
                .plus(pos);
        return Ts.of(String.valueOf(map.get("name")), TsData.ofInternal(start, values));
    }
}
