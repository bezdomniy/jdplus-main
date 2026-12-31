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
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import jdplus.sa.base.api.EstimationPolicy;
import jdplus.sa.base.api.EstimationPolicyType;
import jdplus.sa.base.api.SaDefinition;
import jdplus.sa.base.api.SaItem;
import jdplus.sa.base.api.SaItems;
import jdplus.sa.base.api.SaManager;
import jdplus.sa.base.api.SaProcessingFactory;
import jdplus.sa.base.api.SaSpecification;
import jdplus.sa.base.workspace.SaHandlers;
import jdplus.toolkit.base.api.processing.ProcSpecification;
import jdplus.toolkit.base.api.timeseries.AbstractTsDocument;
import jdplus.toolkit.base.api.timeseries.DynamicTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.StaticTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.TimeSelector;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsDomain;
import jdplus.toolkit.base.api.timeseries.TsFactory;
import jdplus.toolkit.base.api.timeseries.TsInformationType;
import jdplus.toolkit.base.api.timeseries.TsMoniker;
import jdplus.toolkit.base.api.timeseries.ValidityPeriod;
import jdplus.toolkit.base.api.timeseries.calendars.Calendar;
import jdplus.toolkit.base.api.timeseries.calendars.CalendarManager;
import jdplus.toolkit.base.api.timeseries.calendars.ChainedCalendar;
import jdplus.toolkit.base.api.timeseries.calendars.CompositeCalendar;
import jdplus.toolkit.base.api.timeseries.calendars.DayEvent;
import jdplus.toolkit.base.api.timeseries.calendars.EasterRelatedDay;
import jdplus.toolkit.base.api.timeseries.calendars.FixedDay;
import jdplus.toolkit.base.api.timeseries.calendars.FixedWeekDay;
import jdplus.toolkit.base.api.timeseries.calendars.Holiday;
import jdplus.toolkit.base.api.timeseries.calendars.PrespecifiedHoliday;
import jdplus.toolkit.base.api.timeseries.calendars.SingleDate;
import jdplus.toolkit.base.api.timeseries.regression.AdditiveOutlier;
import jdplus.toolkit.base.api.timeseries.regression.ModellingContext;
import jdplus.toolkit.base.api.timeseries.regression.TsDataSuppliers;
import jdplus.toolkit.base.api.timeseries.regression.Variable;
import jdplus.toolkit.base.api.util.WeightedItem;
import jdplus.toolkit.base.workspace.WorkspaceFamily;
import jdplus.toolkit.base.workspace.WorkspaceItemDescriptor;
import jdplus.toolkit.base.workspace.file.FileWorkspace;
import jdplus.tramoseats.base.api.tramo.TramoSpec;
import jdplus.tramoseats.base.api.tramoseats.TramoSeatsSpec;
import jdplus.tramoseats.base.core.tramo.TramoDocument;
import jdplus.tramoseats.base.workspace.TramoSeatsHandlers;
import jdplus.x13.base.api.regarima.RegArimaSpec;
import jdplus.x13.base.api.x13.X13Spec;
import jdplus.x13.base.core.x13.X13Document;
import jdplus.x13.base.workspace.X13Handlers;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.w3c.dom.Node;

/**
 * The files are written and read by the desktop code, the reference.
 */
class WorkspacesTest {

    private final Engine engine = new Engine();

    private static Ts sample(String name) {
        return Ts.of(
                name,
                Engine.parseTs(Json.parseObject(Json.write(EngineTest.sample())))
                        .getData());
    }

    private static WorkspaceItemDescriptor item(WorkspaceFamily family, String name) {
        return new WorkspaceItemDescriptor(
                new WorkspaceItemDescriptor.Key(family, name),
                new WorkspaceItemDescriptor.Attributes(name, false, null));
    }

    /**
     * Does the same as the browser.
     */
    private static Map<String, Object> toNode(org.w3c.dom.Element element) {
        Map<String, Object> result = new LinkedHashMap<>(), attributes = new LinkedHashMap<>();
        for (int i = 0; i < element.getAttributes().getLength(); i++) {
            Node attribute = element.getAttributes().item(i);
            if (!attribute.getNodeName().startsWith("xmlns")) {
                attributes.put(attribute.getLocalName(), attribute.getNodeValue());
            }
        }
        List<Object> children = new ArrayList<>();
        for (Node node = element.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof org.w3c.dom.Element child) {
                children.add(toNode(child));
            }
        }
        if (element.getLocalName().equals("metaData")) {
            // the order is not significant
            children.sort(Comparator.comparing(Object::toString));
        }
        result.put("tag", element.getLocalName());
        result.put("attributes", attributes);
        if (children.isEmpty()) {
            result.put("text", element.getTextContent());
        } else {
            result.put("children", children);
        }
        return result;
    }

    private static Map<String, Object> parse(Path file) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return toNode(factory.newDocumentBuilder().parse(file.toFile()).getDocumentElement());
    }

    private static final String CALENDARS = "Calendars/Calendars.xml";

    /**
     * Does the same as the browser.
     *
     * @return the index, with the "kind", the "entry" and the "warnings" of the items
     */
    private Map<String, Object> read(Path index) throws Exception {
        Path folder = index.resolveSibling(index.getFileName().toString().replace(".xml", ""));
        Map<String, Object> result = call("op", "workspace.index", "file", parse(index));
        List<Map<String, Object>> items = new ArrayList<>(list(result.get("items")));
        if (Files.exists(folder.resolve(CALENDARS))) {
            items.add(new LinkedHashMap<>(
                    Map.of("family", WorkspaceFamily.UTIL_CAL.toString(), "name", "Calendars", "path", CALENDARS)));
        }
        for (Map<String, Object> item : items) {
            if (item.get("path") instanceof String path) {
                item.putAll(call(
                        "op",
                        "workspace.read",
                        "family",
                        item.get("family"),
                        "name",
                        item.get("name"),
                        "file",
                        parse(folder.resolve(path))));
                assertThat(item).as(path).doesNotContainKey("error");
            }
        }
        result.put("items", items);
        return result;
    }

    private Map<String, Object> write(Map<String, Object> item, @Nullable Path file) throws Exception {
        Map<String, Object> result = call(
                "op",
                "workspace.write",
                "kind",
                item.get("kind"),
                "name",
                item.get("name"),
                "entry",
                item.get("entry"),
                "file",
                file == null ? null : parse(file));
        assertThat(result).doesNotContainKey("error");
        return result;
    }

    /**
     * Writes all the items again, even if they have not been modified.
     */
    private void writeAll(Map<String, Object> workspace, Path index) throws Exception {
        List<Map<String, Object>> items = list(workspace.get("items"));
        Files.writeString(index, (String) call(
                        "op",
                        "workspace.writeIndex",
                        "name",
                        workspace.get("name"),
                        "items",
                        items.stream()
                                .filter(o -> !"calendars".equals(o.get("kind")))
                                .toList())
                .get("xml"));
        for (Map<String, Object> item : items) {
            Map<String, Object> result = write(item, null);
            assertThat(result).containsEntry("family", item.get("family"));
            Path file = index.resolveSibling(index.getFileName().toString().replace(".xml", ""))
                    .resolve((String) result.get("repository"))
                    .resolve(item.getOrDefault("file", item.get("name")) + ".xml");
            Files.createDirectories(file.getParent());
            Files.writeString(file, (String) result.get("xml"));
        }
    }

    private static List<String> warnings(Map<String, Object> workspace) {
        return list(workspace.get("items")).stream()
                .flatMap(o -> ((List<?>) o.get("warnings")).stream())
                .map(String.class::cast)
                .toList();
    }

    private static Map<String, Object> find(Map<String, Object> workspace, String name) {
        return list(workspace.get("items")).stream()
                .filter(o -> o.get("name").equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static Map<String, Object> entry(Map<String, Object> workspace, String name) {
        return map(find(workspace, name).get("entry"));
    }

    private Map<String, Object> call(Object... keyValues) {
        Map<String, Object> request = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            request.put((String) keyValues[i], keyValues[i + 1]);
        }
        return Json.parseObject(engine.handle(Json.write(request)));
    }

    private static List<Map<String, Object>> list(Object source) {
        return ((List<?>) source).stream().map(WorkspacesTest::map).toList();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object source) {
        return (Map<String, Object>) source;
    }

    private static double[] values(Object series) {
        return ((List<?>) map(series).get("values"))
                .stream().mapToDouble(o -> o == null ? Double.NaN : (Double) o).toArray();
    }

    private static final Path VERSION2 = Path.of(
            "../../jdplus-main-base/jdplus-toolkit-base-parent/jdplus-toolkit-base-workspace/src/test/resources/generic_ws.xml");

    /**
     * The sample of the version 2 is compared with what the desktop application reads.
     */
    @Test
    void version2() throws Exception {
        Map<String, Object> result = read(VERSION2);
        assertThat(result).containsEntry("name", "my_workspace");
        assertThat(warnings(result)).hasSize(3).allSatisfy(o -> assertThat(o).contains("doesn't contain the data"));
        assertThat(assertSameContent(result, VERSION2)).isEqualTo(11);
    }

    /**
     * @return the number of items
     */
    private static int assertSameContent(Map<String, Object> result, Path index) throws Exception {
        try (FileWorkspace workspace = FileWorkspace.open(index)) {
            for (WorkspaceItemDescriptor descriptor : workspace.getItems()) {
                String name = descriptor.getAttributes().getLabel();
                Map<String, Object> actual = entry(result, name);
                switch (workspace.load(descriptor.getKey())) {
                    case AbstractTsDocument<?, ?> document -> {
                        assertThat(parseSpec(actual, document.getInput()))
                                .as(name)
                                .isEqualTo(document.getSpecification());
                        if (document.getInput() == null) {
                            assertThat(actual).doesNotContainKey("series");
                        } else {
                            assertThat(values(actual.get("series")))
                                    .containsExactly(document.getInput()
                                            .getData()
                                            .getValues()
                                            .toArray());
                        }
                    }
                    case SaItems items -> {
                        List<Map<String, Object>> list = list(actual.get("items"));
                        assertThat(list).hasSameSizeAs(items.getItems()).isNotEmpty();
                        for (int i = 0; i < list.size(); i++) {
                            assertSameItem(list.get(i), items.getItems().get(i));
                        }
                    }
                    case CalendarManager manager ->
                        assertThat(actual.keySet())
                                .containsExactlyInAnyOrder(Stream.of(manager.getNames())
                                        .filter(o -> !o.equals(CalendarManager.DEF))
                                        .toArray(String[]::new));
                    case TsDataSuppliers suppliers ->
                        assertThat(actual.keySet()).containsExactlyInAnyOrder(suppliers.getNames());
                    case ProcSpecification spec ->
                        assertThat(parseSpec(actual, null)).isEqualTo(spec);
                    case Object other -> throw new AssertionError(other);
                }
            }
            return workspace.getItems().size();
        }
    }

    private static Object parseSpec(Map<String, Object> item, @Nullable Ts ts) {
        return Engine.parseSpec(
                Method.valueOf((String) item.get("method")),
                item.get("spec"),
                ts == null ? null : ts.getData().getDomain());
    }

    private static void assertSameItem(Map<String, Object> actual, SaItem expected) {
        Method method = Method.valueOf((String) actual.get("method"));
        TsData data = expected.getDefinition().getTs().getData();
        assertThat(values(actual.get("series")))
                .containsExactly(data.getValues().toArray());
        assertThat(state(method, actual.get("spec"), data))
                .isEqualTo(state(method, expected.getDefinition().getDomainSpec(), data));
        assertThat(state(method, actual.getOrDefault("estimation", actual.get("spec")), data))
                .isEqualTo(state(method, expected.getDefinition().getEstimationSpec(), data));
        if (expected.getEstimation() != null) {
            Map<String, Object> row = map(actual.get("row"));
            assertThat(row)
                    .containsEntry(
                            "quality", expected.getEstimation().getQuality().name());
            assertThat(state(method, row.get("point"), data))
                    .isEqualTo(state(method, expected.getEstimation().getPointSpec(), data));
        }
    }

    /**
     * The frequency may be unspecified (0) in the files.
     */
    private static Object state(Method method, Object spec, TsData data) {
        ProcSpecification result = switch (spec) {
            case String name -> method.specification(name);
            case Map<?, ?> state -> method.read(InformationSets.load(state), data.getDomain());
            default -> (ProcSpecification) spec;
        };
        if (result instanceof SaSpecification sa) {
            result = sa.setFrequency(data.isEmpty() ? 12 : data.getAnnualFrequency());
        }
        return Json.parse(Json.write(InformationSets.save(method.write(result, data.getDomain()))));
    }

    private static final SaItem PROCESSED = processed(SaItem.of(
                    Ts.builder()
                            .name("Book\nSheet")
                            .moniker(TsMoniker.of("Xml", "demetra://tsprovider/Xml/20111201/SERIES?file=a.xml"))
                            .data(sample("x").getData())
                            .type(TsInformationType.Data)
                            .build(),
                    X13Spec.RSA5)
            .withPriority(3)
            .withComment("to <check>\n& \"finish\""));

    private static final SaItem REFRESHED = processed(PROCESSED.refresh(
            new EstimationPolicy(EstimationPolicyType.FixedParameters, null), TsInformationType.None));

    private static final SaItem UNPROCESSED = SaItem.of(sample("unprocessed"), TramoSeatsSpec.RSA3);

    private static SaItem processed(SaItem item) {
        item.process(ModellingContext.getActiveContext(), false);
        return item;
    }

    private static Path createVersion3(Path root) throws IOException {
        ValidityPeriod validity = ValidityPeriod.between(LocalDate.of(1970, 1, 1), LocalDate.of(1990, 12, 31));
        CalendarManager calendars = new CalendarManager();
        calendars.set("BE", new Calendar(new Holiday[] {
            new FixedDay(7, 21, 0.5, validity),
            EasterRelatedDay.julian(1, 1, ValidityPeriod.ALWAYS),
            new FixedWeekDay(9, 1, DayOfWeek.MONDAY),
            new SingleDate(LocalDate.of(1980, 2, 3), 1),
            PrespecifiedHoliday.builder()
                    .event(DayEvent.Ascension)
                    .offset(1)
                    .weight(0.3)
                    .build()
        }));
        calendars.set("noMean", new Calendar(new Holiday[] {new FixedDay(1, 1)}, false));
        calendars.set("chained", new ChainedCalendar("BE", "noMean", LocalDate.of(1985, 1, 1)));
        @SuppressWarnings("unchecked")
        WeightedItem<String>[] weights =
                new WeightedItem[] {new WeightedItem<>("BE", 0.25), new WeightedItem<>("noMean", 0.75)};
        calendars.set("composite", new CompositeCalendar(weights));

        TsDataSuppliers variables = new TsDataSuppliers();
        variables.set("static", new StaticTsDataSupplier(sample("x").getData()));
        variables.set(
                "dynamic",
                new DynamicTsDataSupplier(TsMoniker.of("Xml", "id"), sample("x").getData()));

        X13Document document = new X13Document();
        document.set(X13Spec.RSA3, PROCESSED.getDefinition().getTs());
        document.setMetadata(Map.of("key", "value"));
        TramoDocument empty = new TramoDocument();
        empty.set(TramoSpec.TRfull);

        Path result = root.resolve("My workspace.xml");
        try (FileWorkspace workspace = FileWorkspace.create(result)) {
            workspace.setName("My <workspace>");
            workspace.store(item(WorkspaceFamily.UTIL_CAL, "Calendars"), calendars);
            workspace.store(item(WorkspaceFamily.UTIL_VAR, "Vars-1"), variables);
            for (ProcSpecification spec : TramoSeatsSpec.allSpecifications()) {
                workspace.store(item(TramoSeatsHandlers.SA_SPEC_TRAMOSEATS, spec.display()), spec);
            }
            for (ProcSpecification spec : X13Spec.allSpecifications()) {
                workspace.store(item(X13Handlers.SA_SPEC_X13, "x13" + spec.display()), spec);
            }
            workspace.store(item(TramoSeatsHandlers.SA_SPEC_TRAMOSEATS, "custom"), customSpec());
            workspace.store(item(X13Handlers.SA_DOC_X13, "X13Doc-1"), document);
            workspace.store(item(TramoSeatsHandlers.MOD_DOC_TRAMO, "TramoDoc-1"), empty);
            workspace.store(
                    item(SaHandlers.SA_MULTI, "SAProcessing-1"),
                    SaItems.builder()
                            .meta("Owner", "me")
                            .item(PROCESSED)
                            .item(REFRESHED)
                            .item(UNPROCESSED)
                            .build());
        }
        return result;
    }

    private static TramoSeatsSpec customSpec() {
        TramoSpec tramo = TramoSpec.TRfull;
        return TramoSeatsSpec.RSAfull.toBuilder()
                .tramo(tramo.toBuilder()
                        .transform(tramo.getTransform().toBuilder()
                                .span(TimeSelector.between(
                                        LocalDate.of(1970, 1, 1).atStartOfDay(),
                                        LocalDate.of(1990, 1, 1).atStartOfDay()))
                                .build())
                        .regression(tramo.getRegression().toBuilder()
                                .outlier(Variable.variable(
                                        "o1",
                                        new AdditiveOutlier(
                                                LocalDate.of(1975, 3, 1).atStartOfDay()),
                                        Map.of("a", "b")))
                                .build())
                        .build())
                .build();
    }

    @Test
    void version3(@TempDir Path root) throws Exception {
        Path index = createVersion3(root);
        Map<String, Object> result = read(index);
        assertThat(result).containsEntry("name", "My <workspace>");
        assertThat(warnings(result)).isEmpty();
        assertThat(assertSameContent(result, index))
                .isEqualTo(6 + TramoSeatsSpec.allSpecifications().length + X13Spec.allSpecifications().length);

        List<Map<String, Object>> holidays =
                list(map(entry(result, "Calendars").get("BE")).get("holidays"));
        assertThat(holidays)
                .extracting(o -> o.get("type"))
                .containsExactly("fixed", "easter", "weekday", "single", "event");
        assertThat(holidays.getFirst())
                .containsEntry("weight", 0.5)
                .containsEntry("start", "1970-01-01")
                .containsEntry("end", "1990-12-31");
        assertThat(holidays.get(1)).containsEntry("julian", true).doesNotContainKeys("start", "end");
        assertThat(map(entry(result, "Calendars").get("noMean"))).containsEntry("mean", false);
        assertThat(entry(result, "RSA4")).containsEntry("spec", "RSA4");

        List<Map<String, Object>> items = list(entry(result, "SAProcessing-1").get("items"));
        assertThat(items.get(0))
                .containsEntry("specName", "RSA5")
                .containsEntry("name", "Book\nSheet")
                .doesNotContainKey("estimation");
        assertThat(map(items.get(0).get("meta"))).containsEntry("comment", "to <check>\n& \"finish\"");
        assertThat(map(items.get(0).get("series")).get("name")).asString().doesNotContain("\n");
        assertThat(items.get(1)).containsEntry("policy", "FixedParameters").containsKey("estimation");
        assertThat(items.get(2)).doesNotContainKey("row");

        // same results as the desktop application
        for (int i = 0; i < 2; i++) {
            Map<String, Object> request = new LinkedHashMap<>(items.get(i));
            request.put("op", "batch");
            request.put("outputs", List.of("sa"));
            request.remove("policy");
            Map<String, Object> row = Json.parseObject(engine.handle(Json.write(request)));
            assertThat(row).containsEntry("valid", true);
            assertThat(values(list(row.get("series")).getFirst()))
                    .containsExactly(sa(List.of(PROCESSED, REFRESHED).get(i)), within(1e-6));
        }
    }

    private static double[] sa(SaItem item) {
        return item.getEstimation()
                .getResults()
                .getData("sa", TsData.class)
                .getValues()
                .toArray();
    }

    /**
     * The xml files are the same as those of the desktop application.
     */
    /**
     * Compares the files, character by character, with those of the desktop application when it saves the same workspace.
     */
    private static void assertSameFiles(Path actual, Path source, Path expected) throws IOException {
        try (FileWorkspace from = FileWorkspace.open(source);
                FileWorkspace to = FileWorkspace.create(expected)) {
            to.setName(from.getName());
            for (WorkspaceItemDescriptor item : from.getItems()) {
                to.store(item, from.load(item.getKey()));
            }
        }
        assertThat(actual).hasSameTextualContentAs(expected);
        Map<String, String> texts = textsOf(expected);
        assertThat(texts).isNotEmpty();
        assertThat(textsOf(actual)).isEqualTo(texts);
    }

    private static Map<String, String> textsOf(Path index) throws IOException {
        Path folder = index.resolveSibling(index.getFileName().toString().replace(".xml", ""));
        Map<String, String> result = new TreeMap<>();
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                String path = folder.relativize(file).toString();
                // the desktop application gives random ids to the series without link
                String text = Files.readString(file)
                        .replaceAll("identifier=\"[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}\"", "");
                // unspecified frequency of X-13: -1 when it is missing in the file, 0 in the default specifications
                result.put(
                        path,
                        path.startsWith(X13Handlers.X13SPEC_REPO)
                                ? text.replaceAll("(<item name=\"frequency\">\\s*<integer>)-1<", "$10<")
                                : text);
            }
        }
        return result;
    }

    @Test
    void writeVersion3(@TempDir Path root, @TempDir Path target) throws Exception {
        Path source = createVersion3(root), copy = target.resolve("copy.xml");
        Map<String, Object> workspace = read(source);
        writeAll(workspace, copy);
        assertSameFiles(copy, source, target.resolve("expected.xml"));
        for (Map<String, Object> item : list(workspace.get("items"))) {
            String path = (String) item.get("path");
            Path original = root.resolve("My workspace").resolve(path);
            assertThat(write(item, original)).as(path).doesNotContainKey("xml");
        }
        assertThat(assertSameContent(workspace, copy)).isPositive();
    }

    /**
     * The desktop application must get the same model, whatever the format it expects.
     */
    @ParameterizedTest
    @EnumSource(Method.class)
    void writeDocument(Method method, @TempDir Path root) throws Exception {
        WorkspaceFamily family = switch (method) {
            case X13 -> X13Handlers.SA_DOC_X13;
            case REGARIMA -> X13Handlers.MOD_DOC_REGARIMA;
            case TRAMO -> TramoSeatsHandlers.MOD_DOC_TRAMO;
            case TRAMOSEATS -> TramoSeatsHandlers.SA_DOC_TRAMOSEATS;
        };
        for (String name : method.specificationNames()) {
            Path index = root.resolve(name + ".xml");
            writeAll(
                    Map.of(
                            "name",
                            name,
                            "items",
                            List.of(Map.of(
                                    "kind",
                                    "document",
                                    "family",
                                    family.toString(),
                                    "name",
                                    name,
                                    "file",
                                    name,
                                    "entry",
                                    Map.of(
                                            "method",
                                            method.name(),
                                            "spec",
                                            name,
                                            "series",
                                            Payloads.series("x", sample("x").getData()))))),
                    index);
            try (FileWorkspace workspace = FileWorkspace.open(index)) {
                AbstractTsDocument<?, ?> document = (AbstractTsDocument<?, ?>)
                        workspace.load(item(family, name).getKey());
                ProcSpecification expected = method.specification(name);
                assertThat(document.getSpecification())
                        .as(name)
                        .isIn(
                                expected,
                                expected instanceof SaSpecification sa ? sa.setFrequency(12) : withFrequency(expected));
            }
            assertSameFiles(index, index, root.resolve(name + "-expected.xml"));
        }
    }

    private static ProcSpecification withFrequency(ProcSpecification spec) {
        return switch (spec) {
            case TramoSpec o -> o.toBuilder().frequency(12).build();
            case RegArimaSpec o ->
                o.toBuilder()
                        .basic(o.getBasic().toBuilder().frequency(12).build())
                        .build();
            default -> spec;
        };
    }

    @Test
    void writeVersion2(@TempDir Path target) throws Exception {
        Path copy = target.resolve("copy.xml");
        Map<String, Object> workspace = read(VERSION2);
        writeAll(workspace, copy);
        assertThat(assertSameContent(workspace, copy)).isEqualTo(11);
        for (Map<String, Object> item : list(workspace.get("items"))) {
            assertThat(write(item, VERSION2.resolveSibling("generic_ws").resolve((String) item.get("path"))))
                    .doesNotContainKey("xml");
        }
        assertSameFiles(copy, VERSION2, target.resolve("expected.xml"));
        // comment of an item of the index
        assertThat(parse(copy).toString()).contains("hello world");
        // the links with the data are kept
        try (FileWorkspace a = FileWorkspace.open(VERSION2);
                FileWorkspace b = FileWorkspace.open(copy)) {
            WorkspaceItemDescriptor.Key key =
                    item(SaHandlers.SA_MULTI, "SAProcessing-1").getKey();
            List<SaItem> expected = ((SaItems) a.load(key)).getItems(), actual = ((SaItems) b.load(key)).getItems();
            for (int i = 0; i < expected.size(); i++) {
                assertThat(actual.get(i).getDefinition().getTs().getMeta())
                        .containsKey(TsFactory.ID)
                        .isEqualTo(expected.get(i).getDefinition().getTs().getMeta());
                assertThat(actual.get(i).getMeta()).isEqualTo(expected.get(i).getMeta());
            }
        }
    }

    @Test
    void modifiedItem(@TempDir Path root) throws Exception {
        Path index = createVersion3(root), file = root.resolve("My workspace/SAProcessing/SAProcessing-1.xml");
        // item of a method that is not available
        Files.writeString(
                file,
                Files.readString(file)
                        .replace(
                                "</informationSet>",
                                "<item name=\"sa4\"><subset><item name=\"ts\"><ts name=\"other\"><freq>12</freq>"
                                        + "<firstYear>2000</firstYear><firstPeriod>1</firstPeriod><data>1 2 3</data></ts></item>"
                                        + "<item name=\"domainspec\"><string>unknown</string></item></subset></item></informationSet>"));
        Map<String, Object> workspace = read(index), item = find(workspace, "SAProcessing-1");
        assertThat(warnings(workspace)).singleElement().asString().contains("1 series can't be read");
        assertThat(write(item, file)).doesNotContainKey("xml");

        list(map(item.get("entry")).get("items")).get(2).put("spec", "RSA5");
        Files.writeString(file, (String) write(item, file).get("xml"));

        assertThat(parse(file).toString()).contains("name=other", "unknown");
        try (FileWorkspace desktop = FileWorkspace.open(index)) {
            SaItems items = (SaItems)
                    desktop.load(item(SaHandlers.SA_MULTI, "SAProcessing-1").getKey());
            assertThat(items.getMeta()).containsEntry("Owner", "me");
            assertThat(items.getItems()).hasSize(3);
            assertThat(items.getItems().get(2).getDefinition().getDomainSpec())
                    .isEqualTo(TramoSeatsSpec.RSA5.setFrequency(12));
            SaItem first = items.getItems().getFirst();
            assertThat(first.getName()).isEqualTo(PROCESSED.getName());
            assertThat(first.getComment()).isEqualTo(PROCESSED.getComment());
            assertThat(first.getPriority()).isEqualTo(3);
            assertThat(first.getEstimation().getQuality())
                    .isEqualTo(PROCESSED.getEstimation().getQuality());
            assertThat(first.getDefinition().getTs().getMeta())
                    .containsEntry(TsFactory.SOURCE, "Xml")
                    .containsEntry(TsFactory.ID, "demetra://tsprovider/Xml/20111201/SERIES?file=a.xml");
        }
    }

    /**
     * The new observations are handled like in the desktop application.
     */
    @ParameterizedTest
    @EnumSource(
            value = EstimationPolicyType.class,
            mode = EnumSource.Mode.EXCLUDE,
            names = {"None", "Interactive"})
    void refresh(EstimationPolicyType policy) {
        TsData data = sample("x").getData(), previous = data.drop(0, 5);
        for (SaSpecification spec : List.of(X13Spec.RSA5, TramoSeatsSpec.RSAfull)) {
            SaItem item = processed(SaItem.of(Ts.of("x", previous), spec));
            Map<String, Object> series = Payloads.series("x", data);
            Map<String, Object> actual = call(
                    "op",
                    "batch",
                    "method",
                    Method.of(spec).name(),
                    "spec",
                    spec.display(),
                    "series",
                    series,
                    "policy",
                    policy.name(),
                    "point",
                    InformationSets.save(
                            Method.of(spec).write(item.getEstimation().getPointSpec(), null)),
                    "previousEnd",
                    Workspaces.index(previous.getStart()) + previous.length(),
                    "outputs",
                    List.of("sa"));
            // SaItem#refresh gets the new data from a provider
            TsDomain frozen = switch (policy) {
                case Current -> TsDomain.of(previous.getEnd(), 5);
                case LastOutliers -> previous.getDomain().select(TimeSelector.excluding(0, 12));
                default -> null;
            };
            @SuppressWarnings({"unchecked", "rawtypes"})
            SaSpecification estimation = ((SaProcessingFactory) SaManager.factoryFor(spec))
                    .refreshSpec(
                            item.getEstimation().getPointSpec(),
                            item.getDefinition().getDomainSpec(),
                            policy,
                            frozen);
            SaItem expected = processed(SaItem.builder()
                    .name("x")
                    .definition(SaDefinition.builder()
                            .ts(Ts.of("x", data))
                            .domainSpec(spec)
                            .estimationSpec(estimation)
                            .build())
                    .build());
            assertThat(actual).containsEntry("valid", true);
            assertThat(state(Method.of(spec), actual.get("estimation"), data))
                    .isEqualTo(state(Method.of(spec), estimation, data));
            assertThat(values(list(actual.get("series")).getFirst())).containsExactly(sa(expected), within(1e-6));
        }
    }

    @Test
    void invalidFiles() {
        assertThat((String) call("op", "workspace.index", "file", Map.of("tag", "other"))
                        .get("error"))
                .contains("not a JDemetra+ workspace");
        assertThat((String) call("op", "workspace.read", "family", "a@b", "name", "x", "file", Map.of("tag", "other"))
                        .get("error"))
                .contains("unsupported type of item");
    }
}
