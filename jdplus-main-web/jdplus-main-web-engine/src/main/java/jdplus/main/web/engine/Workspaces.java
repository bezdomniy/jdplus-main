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

import internal.toolkit.base.workspace.file.xml.XmlGenericWorkspace;
import internal.toolkit.base.workspace.file.xml.XmlGenericWorkspaceItem;
import internal.toolkit.base.workspace.file.xml.util.XmlCalendars;
import internal.toolkit.base.workspace.file.xml.util.XmlDynamicTsVariable;
import internal.toolkit.base.workspace.file.xml.util.XmlNamedObject;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariable;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariables;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import jdplus.sa.base.api.EstimationPolicyType;
import jdplus.sa.base.api.SaDefinition;
import jdplus.sa.base.api.SaEstimation;
import jdplus.sa.base.api.SaItem;
import jdplus.sa.base.api.SaItems;
import jdplus.sa.base.api.SaSpecification;
import jdplus.sa.base.information.SaItemsMapping;
import jdplus.sa.base.workspace.SaHandlers;
import jdplus.toolkit.base.api.information.Explorable;
import jdplus.toolkit.base.api.information.Information;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.information.InformationSetSerializerEx;
import jdplus.toolkit.base.api.processing.ProcQuality;
import jdplus.toolkit.base.api.processing.ProcSpecification;
import jdplus.toolkit.base.api.timeseries.AbstractTsDocument;
import jdplus.toolkit.base.api.timeseries.DynamicTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.StaticTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsDataSupplier;
import jdplus.toolkit.base.api.timeseries.TsDomain;
import jdplus.toolkit.base.api.timeseries.TsInformationType;
import jdplus.toolkit.base.api.timeseries.TsMoniker;
import jdplus.toolkit.base.api.timeseries.TsPeriod;
import jdplus.toolkit.base.api.timeseries.calendars.CalendarManager;
import jdplus.toolkit.base.api.timeseries.regression.TsDataSuppliers;
import jdplus.toolkit.base.api.util.MultiLineNameUtil;
import jdplus.toolkit.base.api.util.Paths;
import jdplus.toolkit.base.information.TsDocumentMapping;
import jdplus.toolkit.base.workspace.WorkspaceFamily;
import jdplus.toolkit.base.workspace.file.spi.FamilyHandler;
import jdplus.toolkit.base.xml.information.XmlInformationSet;
import jdplus.toolkit.base.xml.information.XmlTsData;
import jdplus.tramoseats.base.information.TramoSeatsSpecMapping;
import jdplus.tramoseats.base.information.TramoSpecMapping;
import jdplus.tramoseats.base.workspace.TramoSeatsHandlers;
import jdplus.x13.base.information.RegArimaSpecMapping;
import jdplus.x13.base.information.X13SpecMapping;
import jdplus.x13.base.workspace.X13Handlers;
import org.jspecify.annotations.Nullable;

/**
 * Converts the workspaces of the desktop application: an index and a file by item, whose content is described by its
 * family. What is not used by the web application is kept in the properties "origin", "name", "meta", "priority" and
 * "policy", to be written back.
 */
@lombok.experimental.UtilityClass
class Workspaces {

    private static final String NO_DATA = "the workspace doesn't contain the data of ";

    /**
     * @param repository folder of the files
     */
    private record ItemType(String kind, @Nullable Method method, WorkspaceFamily family, String repository) {}

    private static final List<ItemType> TYPES = List.of(
            new ItemType("batch", null, SaHandlers.SA_MULTI, SaHandlers.REPOSITORY),
            new ItemType("calendars", null, WorkspaceFamily.UTIL_CAL, FamilyHandler.CALENDAR_REPO),
            new ItemType("variables", null, WorkspaceFamily.UTIL_VAR, FamilyHandler.VARS_REPO),
            new ItemType("spec", Method.X13, X13Handlers.SA_SPEC_X13, X13Handlers.X13SPEC_REPO),
            new ItemType("spec", Method.REGARIMA, X13Handlers.MOD_SPEC_REGARIMA, X13Handlers.REGARIMASPEC_REPO),
            new ItemType(
                    "spec",
                    Method.TRAMOSEATS,
                    TramoSeatsHandlers.SA_SPEC_TRAMOSEATS,
                    TramoSeatsHandlers.TRAMOSEATSSPEC_REPO),
            new ItemType("spec", Method.TRAMO, TramoSeatsHandlers.MOD_SPEC_TRAMO, TramoSeatsHandlers.TRAMOSPEC_REPO),
            new ItemType("document", Method.X13, X13Handlers.SA_DOC_X13, X13Handlers.X13DOC_REPO),
            new ItemType("document", Method.REGARIMA, X13Handlers.MOD_DOC_REGARIMA, X13Handlers.REGARIMADOC_REPO),
            new ItemType(
                    "document",
                    Method.TRAMOSEATS,
                    TramoSeatsHandlers.SA_DOC_TRAMOSEATS,
                    TramoSeatsHandlers.TRAMOSEATSDOC_REPO),
            new ItemType("document", Method.TRAMO, TramoSeatsHandlers.MOD_DOC_TRAMO, TramoSeatsHandlers.TRAMODOC_REPO));

    /**
     * @return the name of the workspace and its items; "path" is missing for the unsupported ones
     */
    static Map<String, Object> readIndex(String file) {
        XmlGenericWorkspace source = WorkspaceXml.INDEX.parse(file);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("name", source.name);
        result.put(
                "items",
                source.items == null
                        ? List.of()
                        : Stream.of(source.items).map(Workspaces::readIndexItem).toList());
        return result;
    }

    private static Map<String, Object> readIndexItem(XmlGenericWorkspaceItem source) {
        String family = Objects.requireNonNullElse(source.family, ""),
                name = Objects.requireNonNullElse(source.name, "");
        String file = Objects.requireNonNullElse(source.file, name);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("family", family);
        result.put("name", name);
        result.put("file", file);
        result.put("readOnly", source.readOnly);
        result.put("comments", source.comments);
        typeOf(family).ifPresent(type -> result.put("path", pathOf(type.repository(), file)));
        return result;
    }

    private static Optional<ItemType> typeOf(String family) {
        WorkspaceFamily parsed = WorkspaceFamily.parse(family);
        return TYPES.stream().filter(type -> type.family().equals(parsed)).findFirst();
    }

    private static String pathOf(String repository, String file) {
        return repository + "/" + Paths.changeExtension(file, "xml");
    }

    static Map<String, Object> writeIndex(String name, List<?> items) {
        XmlGenericWorkspace result = new XmlGenericWorkspace();
        result.name = name;
        result.items = items.stream().map(o -> writeIndexItem((Map<?, ?>) o)).toArray(XmlGenericWorkspaceItem[]::new);
        return Map.of("xml", WorkspaceXml.INDEX.format(result));
    }

    private static XmlGenericWorkspaceItem writeIndexItem(Map<?, ?> source) {
        XmlGenericWorkspaceItem result = new XmlGenericWorkspaceItem();
        result.family = (String) source.get("family");
        result.name = (String) source.get("name");
        result.file = (String) source.get("file");
        result.readOnly = Boolean.TRUE.equals(source.get("readOnly"));
        result.comments = (String) source.get("comments");
        return result;
    }

    /**
     * @return the kind of item, its content and what can't be used
     */
    static Map<String, Object> read(String family, String name, String file) {
        ItemType type = typeOf(family)
                .orElseThrow(() -> new IllegalArgumentException("unsupported type of item (" + family + ")"));
        List<String> warnings = new ArrayList<>();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("kind", type.kind());
        result.put("entry", read(type, name, file, warnings));
        result.put("warnings", warnings);
        return result;
    }

    private static Map<String, Object> read(ItemType type, String name, String file, List<String> warnings) {
        return switch (type.kind()) {
            case "calendars" -> readCalendars(WorkspaceXml.CALENDARS.parse(file).create());
            case "variables" -> readVariables(name, WorkspaceXml.VARIABLES.parse(file), warnings);
            case "batch" ->
                readBatch(name, WorkspaceXml.INFORMATION_SET.parse(file).create(), warnings);
            case "spec" ->
                readSpecification(type, WorkspaceXml.INFORMATION_SET.parse(file).create());
            default ->
                readDocument(
                        type, name, WorkspaceXml.INFORMATION_SET.parse(file).create(), warnings);
        };
    }

    /**
     * Writes an item. There is no "xml" in the result if the item has the same content as the "file" of the request.
     */
    static Map<String, Object> write(Map<String, Object> request) {
        String kind = (String) request.get("kind"), name = (String) request.get("name");
        Map<?, ?> entry = (Map<?, ?>) request.get("entry");
        ItemType type = TYPES.stream()
                .filter(o -> o.kind().equals(kind)
                        && (o.method() == null || o.method().name().equals(entry.get("method"))))
                .findFirst()
                .orElseThrow();
        String file = (String) request.get("file");
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("family", type.family().toString());
        result.put("repository", type.repository());
        if (file == null || !same(Json.parse(Json.write(read(type, name, file, new ArrayList<>()))), entry)) {
            result.put("xml", write(type, entry, file));
        }
        return result;
    }

    private static String write(ItemType type, Map<?, ?> entry, @Nullable String file) {
        return switch (type.kind()) {
            case "calendars" -> {
                CalendarManager manager = new CalendarManager();
                entry.forEach(
                        (name, calendar) -> manager.set((String) name, Contexts.parseCalendar((Map<?, ?>) calendar)));
                XmlCalendars result = new XmlCalendars();
                result.copy(manager);
                yield WorkspaceXml.CALENDARS.format(result);
            }
            case "variables" -> {
                TsDataSuppliers variables = new TsDataSuppliers();
                entry.forEach((name, series) -> variables.set((String) name, supplier(parseTs(series))));
                XmlTsVariables result = new XmlTsVariables();
                result.copy(variables);
                yield WorkspaceXml.VARIABLES.format(result);
            }
            case "batch" -> format(writeBatch(entry, file));
            case "spec" ->
                format(serializer(type.method()).write(parseSpec(type.method(), entry.get("spec"), null), false));
            default -> format(writeDocument(type.method(), type.method().newDocument(), entry));
        };
    }

    private static String format(InformationSet info) {
        XmlInformationSet result = new XmlInformationSet();
        result.copy(info);
        return WorkspaceXml.INFORMATION_SET.format(result);
    }

    private static TsDataSupplier supplier(Ts ts) {
        TsData data = ts.getData();
        return ts.getMoniker().isProvided()
                ? new DynamicTsDataSupplier(ts.getMoniker(), data.isEmpty() ? null : data)
                : new StaticTsDataSupplier(data);
    }

    /**
     * Compares the contents of two json values, a missing property being the same as null.
     */
    private static boolean same(@Nullable Object a, @Nullable Object b) {
        if (a instanceof Number x && b instanceof Number y) {
            return x.doubleValue() == y.doubleValue();
        }
        if (a instanceof List<?> x && b instanceof List<?> y) {
            return x.size() == y.size() && IntStream.range(0, x.size()).allMatch(i -> same(x.get(i), y.get(i)));
        }
        if (a instanceof Map<?, ?> x && b instanceof Map<?, ?> y) {
            return Stream.concat(x.keySet().stream(), y.keySet().stream())
                    .distinct()
                    .allMatch(key -> same(x.get(key), y.get(key)));
        }
        return Objects.equals(a, b);
    }

    @SuppressWarnings("unchecked")
    private static InformationSetSerializerEx<ProcSpecification, TsDomain> serializer(Method method) {
        InformationSetSerializerEx<?, TsDomain> result = switch (method) {
            case X13 -> X13SpecMapping.SERIALIZER_V3;
            case REGARIMA -> RegArimaSpecMapping.SERIALIZER_V3;
            case TRAMOSEATS -> TramoSeatsSpecMapping.SERIALIZER_V3;
            case TRAMO -> TramoSpecMapping.SERIALIZER_V3;
        };
        return (InformationSetSerializerEx<ProcSpecification, TsDomain>) result;
    }

    /**
     * The desktop application reads and writes the specifications of these documents in the legacy format, even if
     * there is a handler for the current one: it would get another model from the current format. The serializers of
     * the current format can read both.
     */
    @SuppressWarnings("unchecked")
    private static InformationSetSerializerEx<ProcSpecification, TsDomain> documentWriter(Method method) {
        InformationSetSerializerEx<?, TsDomain> result = switch (method) {
            case X13 -> X13SpecMapping.SERIALIZER_V3;
            case REGARIMA -> RegArimaSpecMapping.SERIALIZER_LEGACY;
            case TRAMOSEATS -> TramoSeatsSpecMapping.SERIALIZER_LEGACY;
            case TRAMO -> TramoSpecMapping.SERIALIZER_LEGACY;
        };
        return (InformationSetSerializerEx<ProcSpecification, TsDomain>) result;
    }

    private static Map<String, Object> readSpecification(ItemType type, InformationSet info) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("method", type.method().name());
        result.put("spec", spec(type.method(), serializer(type.method()).read(info), null));
        return result;
    }

    private static Map<String, Object> readDocument(
            ItemType type, String name, InformationSet info, List<String> warnings) {
        AbstractTsDocument<ProcSpecification, ?> document = type.method().newDocument();
        readDocument(type.method(), document, info);
        Map<String, Object> result = new LinkedHashMap<>();
        Ts input = document.getInput();
        result.put("method", type.method().name());
        result.put(
                "spec",
                spec(
                        type.method(),
                        document.getSpecification(),
                        input == null ? null : input.getData().getDomain()));
        if (input != null) {
            result.put("series", series(input.getName(), input));
            if (input.getData().isEmpty()) {
                warnings.add(name + ": " + NO_DATA + "its series (" + MultiLineNameUtil.join(input.getName()) + ")");
            }
        }
        putMeta(result, document.getMetadata());
        return result;
    }

    private static <R extends Explorable> void readDocument(
            Method method, AbstractTsDocument<ProcSpecification, R> document, InformationSet info) {
        TsDocumentMapping.read(info, serializer(method), document);
    }

    private static <R extends Explorable> InformationSet writeDocument(
            Method method, AbstractTsDocument<ProcSpecification, R> document, Map<?, ?> entry) {
        Ts ts = entry.get("series") == null ? null : parseTs(entry.get("series"));
        ProcSpecification spec = parseSpec(
                method, entry.get("spec"), ts == null ? null : ts.getData().getDomain());
        if (ts == null) {
            document.set(spec);
        } else {
            document.set(spec, ts);
        }
        document.setMetadata(meta(entry));
        return TsDocumentMapping.write(document, documentWriter(method), false, true);
    }

    private static Map<String, Object> readBatch(String name, InformationSet info, List<String> warnings) {
        SaItems source = SaItemsMapping.SERIALIZER_V3.read(info);
        if (source == null) {
            throw new IllegalArgumentException("invalid multi-processing");
        }
        int unread = info.select(ITEMS, InformationSet.class).size()
                - source.getItems().size();
        if (unread > 0) {
            warnings.add(name + ": " + unread + " series can't be read, but will be kept in the workspace");
        }
        String missing = source.getItems().stream()
                .filter(item -> item.getDefinition().getTs().getData().isEmpty())
                .map(item -> MultiLineNameUtil.join(item.getName()))
                .collect(Collectors.joining(", "));
        if (!missing.isEmpty()) {
            warnings.add(name + ": " + NO_DATA + "some series (" + missing + ")");
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("items", source.getItems().stream().map(Workspaces::readItem).toList());
        putMeta(result, source.getMeta());
        return result;
    }

    private static final String ITEMS = "sa*";

    private static InformationSet writeBatch(Map<?, ?> entry, @Nullable String file) {
        InformationSet result = SaItemsMapping.SERIALIZER_V3.write(
                SaItems.builder()
                        .meta(meta(entry))
                        .items(((List<?>) entry.get("items"))
                                .stream().map(o -> parseItem((Map<?, ?>) o)).toList())
                        .build(),
                false);
        if (file != null) {
            copyUnreadItems(WorkspaceXml.INFORMATION_SET.parse(file).create(), result);
        }
        return result;
    }

    /**
     * Keeps the items that can't be read, for example those of the methods of other plugins.
     */
    private static void copyUnreadItems(InformationSet source, InformationSet target) {
        List<Information<InformationSet>> items = source.select(ITEMS, InformationSet.class);
        SaItems read = SaItemsMapping.SERIALIZER_V3.read(source);
        if (read == null || read.getItems().size() == items.size()) {
            return;
        }
        InformationSet sourceSpecs = source.getSubSet(SaItemsMapping.DOMAIN_SPECS),
                targetSpecs = target.subSet(SaItemsMapping.DOMAIN_SPECS);
        int index = target.select(ITEMS, InformationSet.class).size();
        for (Information<InformationSet> item : items) {
            InformationSet single = new InformationSet();
            single.set(SaItemsMapping.DOMAIN_SPECS, sourceSpecs);
            single.set(item.getName(), item.getValue());
            if (SaItemsMapping.SERIALIZER_V3.read(single).getItems().isEmpty()) {
                String key = item.getValue().get("domainspec", String.class);
                InformationSet spec = key == null ? null : sourceSpecs.getSubSet(key);
                if (spec != null) {
                    // unique name: the others have been given by the serializer
                    String name = "unread_" + key;
                    targetSpecs.set(name, spec);
                    item.getValue().set("domainspec", name);
                }
                target.set("sa" + (++index), item.getValue());
            }
        }
    }

    private static Map<String, Object> readItem(SaItem item) {
        SaDefinition definition = item.getDefinition();
        SaSpecification spec = definition.getDomainSpec(), estimationSpec = definition.getEstimationSpec();
        Method method = Method.of(spec);
        TsData data = definition.getTs().getData();
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Object> series = series(item.getName(), definition.getTs());
        result.put("series", series);
        if (!item.getName().equals(series.get("name"))) {
            result.put("name", item.getName());
        }
        result.put("method", method.name());
        Object ref = spec(method, spec, data.getDomain());
        result.put("spec", ref);
        result.put("specName", ref instanceof String text ? text : spec.display());
        if (!estimationSpec.equals(spec)) {
            result.put("estimation", spec(method, estimationSpec, data.getDomain()));
        }
        if (definition.getPolicy() != EstimationPolicyType.None) {
            result.put("policy", definition.getPolicy().name());
        }
        if (item.getPriority() > 0) {
            result.put("priority", item.getPriority());
        }
        putMeta(result, item.getMeta());
        SaEstimation estimation = item.getEstimation();
        if (estimation != null && estimation.getPointSpec() != null) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("valid", true);
            row.put("spec", spec.display());
            if (estimation.getQuality() != null) {
                row.put("quality", estimation.getQuality().name());
            }
            row.put("point", InformationSets.save(method.write(estimation.getPointSpec(), data.getDomain())));
            row.put("end", index(data.getStart()) + data.length());
            result.put("row", row);
        }
        return result;
    }

    private static SaItem parseItem(Map<?, ?> source) {
        Method method = Method.valueOf((String) source.get("method"));
        Ts ts = parseTs(source.get("series"));
        TsDomain domain = ts.getData().getDomain();
        SaDefinition.Builder definition = SaDefinition.builder().ts(ts).domainSpec((SaSpecification)
                parseSpec(method, source.get("spec"), domain));
        if (source.get("estimation") != null) {
            definition.estimationSpec((SaSpecification) parseSpec(method, source.get("estimation"), domain));
        }
        if (source.get("policy") instanceof String policy) {
            definition.policy(EstimationPolicyType.valueOf(policy));
        }
        SaItem.Builder result = SaItem.builder()
                .name(
                        source.get("name") instanceof String name
                                ? name
                                : (String) ((Map<?, ?>) source.get("series")).get("name"))
                .definition(definition.build())
                .priority(source.get("priority") instanceof Number n ? n.intValue() : 0)
                .meta(meta(source));
        if (source.get("row") instanceof Map<?, ?> row && row.get("point") != null) {
            result.estimation(SaEstimation.builder()
                    .pointSpec((SaSpecification) parseSpec(method, row.get("point"), domain))
                    .quality(
                            row.get("quality") instanceof String quality
                                    ? ProcQuality.valueOf(quality)
                                    : ProcQuality.Undefined)
                    .build());
        }
        return result.build();
    }

    /**
     * @return name of a default specification or saved state
     */
    static Object spec(Method method, ProcSpecification spec, @Nullable TsDomain domain) {
        for (String name : method.specificationNames()) {
            ProcSpecification candidate = method.specification(name);
            if (candidate.equals(spec)
                    || (domain != null
                            && candidate instanceof SaSpecification sa
                            && sa.setFrequency(domain.getAnnualFrequency()).equals(spec))) {
                return name;
            }
        }
        return InformationSets.save(method.write(spec, domain));
    }

    private static ProcSpecification parseSpec(Method method, Object source, @Nullable TsDomain domain) {
        return Engine.parseSpec(method, source, domain);
    }

    private static Map<String, Object> readVariables(String group, XmlTsVariables source, List<String> warnings) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (source.isEmpty()) {
            return result;
        }
        for (XmlNamedObject variable : source.vars) {
            XmlTsData data = variable instanceof XmlDynamicTsVariable o ? o.tsdata : ((XmlTsVariable) variable).tsdata;
            Ts ts = Ts.builder()
                    .name(variable.name)
                    .moniker(
                            variable instanceof XmlDynamicTsVariable o && o.moniker != null
                                    ? o.moniker.create()
                                    : TsMoniker.NULL)
                    .data(data == null || data.data == null ? NO_VALUES : data.create())
                    .build();
            if (ts.getData().isEmpty()) {
                warnings.add(group + "." + variable.name + ": " + NO_DATA + "this variable"
                        + (ts.getMoniker().isProvided() ? " (" + ts.getMoniker().getSource() + ")" : ""));
            }
            result.put(variable.name, series(variable.name, ts));
        }
        return result;
    }

    private static final TsData NO_VALUES = TsData.empty(TsPeriod.monthly(2000, 1), "No data");

    private static Map<String, Object> readCalendars(CalendarManager manager) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String name : manager.getNames()) {
            if (!name.equals(CalendarManager.DEF)) {
                result.put(name, Contexts.toJson(manager.get(name)));
            }
        }
        return result;
    }

    /**
     * @return a series with its "origin": what is needed to create the same Ts
     */
    private static Map<String, Object> series(String name, Ts ts) {
        if (!ts.getData().isEmpty() && ts.getData().getAnnualFrequency() <= 0) {
            throw new IllegalArgumentException("unsupported frequency (" + MultiLineNameUtil.join(name) + ")");
        }
        String label = MultiLineNameUtil.join(name);
        Map<String, Object> result = Payloads.series(label, ts.getData().isEmpty() ? NO_VALUES : ts.getData());
        Map<String, Object> origin = new LinkedHashMap<>();
        if (!ts.getName().equals(label)) {
            origin.put("name", ts.getName());
        }
        if (ts.getMoniker().isProvided()) {
            origin.put("source", ts.getMoniker().getSource());
        }
        if (!ts.getMoniker().getId().isEmpty()) {
            origin.put("id", ts.getMoniker().getId());
        }
        putMeta(origin, ts.getMeta());
        if (!origin.isEmpty()) {
            result.put("origin", origin);
        }
        return result;
    }

    private static Ts parseTs(Object source) {
        Ts ts = Engine.parseTs(source);
        Map<?, ?> origin = ((Map<?, ?>) source).get("origin") instanceof Map<?, ?> map ? map : Map.of();
        String provider = origin.get("source") instanceof String text ? text : "";
        Ts.Builder result = Ts.builder()
                .name(origin.get("name") instanceof String name ? name : ts.getName())
                .moniker(TsMoniker.of(provider, origin.get("id") instanceof String id ? id : idOf(ts)))
                .meta(meta(origin));
        return ts.getData().isEmpty()
                ? result.type(TsInformationType.None).build()
                : result.data(ts.getData()).type(TsInformationType.UserDefined).build();
    }

    /**
     * Not random: the content of the files must not change when the series are the same.
     */
    private static String idOf(Ts ts) {
        return new UUID(
                        ts.getName().hashCode(),
                        Arrays.hashCode(ts.getData().getValues().toArray()))
                .toString();
    }

    /**
     * @return number of periods since year 0
     */
    static int index(TsPeriod period) {
        return period.year() * period.annualFrequency() + period.annualPosition();
    }

    private static void putMeta(Map<String, Object> target, @Nullable Map<String, String> meta) {
        if (meta != null && !meta.isEmpty()) {
            target.put("meta", new TreeMap<>(meta));
        }
    }

    /**
     * @return a map with the same order as in the desktop application
     */
    private static Map<String, String> meta(Map<?, ?> source) {
        Map<String, String> result = new HashMap<>();
        if (source.get("meta") instanceof Map<?, ?> meta) {
            meta.forEach((key, value) -> result.put((String) key, (String) value));
        }
        return result;
    }
}
