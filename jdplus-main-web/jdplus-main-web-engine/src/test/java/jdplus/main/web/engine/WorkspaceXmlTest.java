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

import internal.toolkit.base.workspace.file.xml.XmlGenericWorkspace;
import internal.toolkit.base.workspace.file.xml.XmlGenericWorkspaceItem;
import internal.toolkit.base.workspace.file.xml.util.XmlCalendars;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariables;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import jdplus.main.web.engine.WorkspaceXml.Element;
import jdplus.toolkit.base.api.data.Parameter;
import jdplus.toolkit.base.api.data.ParameterType;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.math.matrices.Matrix;
import jdplus.toolkit.base.api.processing.AlgorithmDescriptor;
import jdplus.toolkit.base.api.stats.StatisticalTest;
import jdplus.toolkit.base.api.timeseries.DynamicTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.StaticTsDataSupplier;
import jdplus.toolkit.base.api.timeseries.TimeSelector;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsCollection;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsInformationType;
import jdplus.toolkit.base.api.timeseries.TsMoniker;
import jdplus.toolkit.base.api.timeseries.TsPeriod;
import jdplus.toolkit.base.api.timeseries.TsUnit;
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
import jdplus.toolkit.base.api.timeseries.regression.RegressionItem;
import jdplus.toolkit.base.api.timeseries.regression.TsDataSuppliers;
import jdplus.toolkit.base.api.util.WeightedItem;
import jdplus.toolkit.base.xml.information.XmlInformationSet;
import nbbrd.io.xml.bind.Jaxb;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/**
 * Compares the xml with the one of JAXB, used by the desktop application, for random contents.
 */
class WorkspaceXmlTest {

    private static final String NAMESPACE = "xmlns=\"ec/tss.core\"";

    @TempDir
    private Path folder;

    private Random random = new Random(0);

    // --- random contents

    private <T> T oneOf(List<T> values) {
        return values.get(random.nextInt(values.size()));
    }

    private <T> T[] array(int max, IntFunction<T[]> factory, IntFunction<T> item) {
        return IntStream.range(0, random.nextInt(max + 1)).mapToObj(item).toArray(factory);
    }

    private double number() {
        return switch (random.nextInt(3)) {
            case 0 ->
                oneOf(List.of(
                        0d,
                        -0d,
                        Double.NaN,
                        Double.POSITIVE_INFINITY,
                        Double.NEGATIVE_INFINITY,
                        Double.MIN_VALUE,
                        Double.MAX_VALUE,
                        1e-3,
                        9.99e-4,
                        1e7,
                        123456.789));
            case 1 -> Double.longBitsToDouble(random.nextLong());
            default -> 100 * random.nextGaussian();
        };
    }

    private double[] numbers(int max) {
        return random.doubles(random.nextInt(max + 1)).map(o -> number()).toArray();
    }

    private String text() {
        return oneOf(List.of(
                "", " ", "a", "a\nb", "\t", "x\r\ny", "&<>\"'", "é€", "😀", "  lead", "]]>", "\u0085", "\u2028", "12"));
    }

    private Map<String, String> metaData() {
        Map<String, String> result = new LinkedHashMap<>();
        for (int i = random.nextInt(4); i > 0; i--) {
            result.put("key" + i, text());
        }
        return result;
    }

    private LocalDate date() {
        return LocalDate.of(1900 + random.nextInt(200), 1 + random.nextInt(12), 1 + random.nextInt(28));
    }

    private TsData data() {
        TsUnit unit = oneOf(List.of(
                TsUnit.P1M, TsUnit.P2M, TsUnit.P3M, TsUnit.P4M, TsUnit.P6M, TsUnit.P1Y, TsUnit.P1D, TsUnit.PT1H));
        LocalDateTime start = date().withDayOfMonth(1).atStartOfDay();
        return TsData.ofInternal(TsPeriod.of(unit, start), numbers(5));
    }

    private TsMoniker moniker() {
        return oneOf(List.of(TsMoniker.NULL, TsMoniker.of("", "id"), TsMoniker.of("Xml", text())));
    }

    private Ts series() {
        Ts.Builder result = Ts.builder().name(text()).moniker(moniker()).meta(metaData());
        return random.nextInt(5) == 0
                ? result.type(TsInformationType.None).build()
                : result.type(TsInformationType.UserDefined).data(data()).build();
    }

    private TimeSelector span() {
        LocalDateTime start = date().atStartOfDay();
        return oneOf(List.of(
                TimeSelector.all(),
                TimeSelector.none(),
                TimeSelector.from(start),
                TimeSelector.to(start),
                TimeSelector.between(start, start.plusYears(1)),
                TimeSelector.first(random.nextInt(50)),
                TimeSelector.last(random.nextInt(50)),
                TimeSelector.excluding(random.nextInt(5), random.nextInt(5))));
    }

    private Parameter parameter() {
        ParameterType type = oneOf(List.of(ParameterType.values()));
        return type == ParameterType.Undefined ? Parameter.undefined() : Parameter.of(number(), type);
    }

    private enum Simple {
        VALUE
    }

    private enum WithBody {
        VALUE {}
    }

    private static final int TYPES = 23;

    private Object value(int type) {
        return switch (type) {
            case 0 -> random.nextBoolean();
            case 1 -> number();
            case 2 -> random.nextInt();
            case 3 -> text();
            case 4 -> random.ints(random.nextInt(4)).toArray();
            case 5 -> numbers(3);
            case 6 -> new boolean[][] {{}, {true}, {false, true}}[random.nextInt(3)];
            case 7 -> array(3, String[]::new, i -> text());
            case 8 -> new AlgorithmDescriptor(text(), text(), text());
            case 9 -> data();
            case 10 -> series();
            case 11 ->
                TsCollection.builder()
                        .name(text())
                        .moniker(moniker())
                        .type(TsInformationType.UserDefined)
                        .meta(metaData())
                        .items(List.of(array(2, Ts[]::new, i -> series())))
                        .build();
            case 12 -> moniker();
            case 13 -> oneOf(List.of(TsUnit.P1M, TsUnit.P7D, TsUnit.PT1H));
            case 14 -> span();
            case 15 -> new StatisticalTest(number(), random.nextDouble(), text());
            case 16 -> new RegressionItem(number(), number(), number(), text());
            case 17 -> parameter();
            case 18 -> array(3, Parameter[]::new, i -> random.nextInt(10) == 0 ? null : parameter());
            case 19 -> Simple.VALUE;
            // not written by the desktop application
            case 20 -> WithBody.VALUE;
            case 21 -> Matrix.of(new double[] {1, 2}, 2, 1);
            default -> 5L;
        };
    }

    private InformationSet information(int depth) {
        InformationSet result = new InformationSet();
        for (int i = random.nextInt(6); i > 0; i--) {
            boolean nested = depth > 0 && random.nextInt(3) == 0;
            result.set("item" + i, nested ? information(depth - 1) : value(random.nextInt(TYPES)));
        }
        return result;
    }

    private Holiday holiday() {
        double weight = random.nextBoolean() ? 1 : random.nextDouble();
        LocalDate start = date();
        ValidityPeriod period = oneOf(List.of(
                ValidityPeriod.ALWAYS,
                ValidityPeriod.from(start),
                ValidityPeriod.to(start),
                ValidityPeriod.between(start, start.plusYears(1))));
        return switch (random.nextInt(6)) {
            case 0 -> new FixedDay(1 + random.nextInt(12), 1 + random.nextInt(28), weight, period);
            case 1 ->
                new FixedWeekDay(
                        1 + random.nextInt(12),
                        1 + random.nextInt(4),
                        oneOf(List.of(DayOfWeek.values())),
                        weight,
                        period);
            case 2 -> EasterRelatedDay.julian(random.nextInt(60) - 10, weight, period);
            case 3 -> EasterRelatedDay.gregorian(random.nextInt(3), weight, period);
            case 4 -> new SingleDate(date(), weight);
            default ->
                PrespecifiedHoliday.builder()
                        .event(oneOf(List.of(DayEvent.values())))
                        .offset(random.nextInt(3))
                        .julian(random.nextBoolean())
                        .weight(weight)
                        .validityPeriod(period)
                        .build();
        };
    }

    @SuppressWarnings("unchecked")
    private CalendarManager calendars() {
        CalendarManager result = new CalendarManager();
        for (int i = random.nextInt(5); i > 0; i--) {
            result.set(
                    "calendar" + i + text(),
                    switch (random.nextInt(4)) {
                        case 0 -> new ChainedCalendar(text(), text(), date());
                        case 1 ->
                            new CompositeCalendar(
                                    array(3, WeightedItem[]::new, o -> new WeightedItem<>(text(), number())));
                        default -> new Calendar(array(4, Holiday[]::new, o -> holiday()), random.nextBoolean());
                    });
        }
        return result;
    }

    private Map<String, Ts> variables() {
        Map<String, Ts> result = new LinkedHashMap<>();
        for (int i = random.nextInt(4); i > 0; i--) {
            boolean linked = random.nextBoolean();
            TsData data = data();
            result.put(
                    "x" + i,
                    Ts.builder()
                            .name("x" + i)
                            .type(TsInformationType.UserDefined)
                            .moniker(linked ? TsMoniker.of("Xml", text()) : TsMoniker.NULL)
                            // like the missing series
                            .data(linked && data.isEmpty() ? TsData.empty("No data") : data)
                            .build());
        }
        return result;
    }

    private XmlGenericWorkspace index() {
        XmlGenericWorkspace result = new XmlGenericWorkspace();
        result.name = random.nextInt(5) == 0 ? null : text();
        result.items = array(4, XmlGenericWorkspaceItem[]::new, i -> {
            XmlGenericWorkspaceItem item = new XmlGenericWorkspaceItem();
            item.family = "Seasonal adjustment@multi-documents";
            item.name = text();
            item.file = "file" + i;
            item.readOnly = random.nextBoolean();
            item.comments = random.nextBoolean() ? null : text();
            return item;
        });
        return result;
    }

    // --- JAXB

    private static XmlInformationSet toXml(InformationSet source) {
        XmlInformationSet result = new XmlInformationSet();
        result.copy(source);
        return result;
    }

    private static XmlCalendars toXml(CalendarManager source) {
        XmlCalendars result = new XmlCalendars();
        result.copy(source);
        return result;
    }

    private static XmlTsVariables toXml(Map<String, Ts> source) {
        TsDataSuppliers suppliers = new TsDataSuppliers();
        source.forEach((name, ts) -> suppliers.set(
                name,
                ts.getMoniker().isProvided()
                        ? new DynamicTsDataSupplier(
                                ts.getMoniker(), ts.getData().isEmpty() ? null : ts.getData())
                        : new StaticTsDataSupplier(ts.getData())));
        XmlTsVariables result = new XmlTsVariables();
        result.copy(suppliers);
        return result;
    }

    @SuppressWarnings("unchecked")
    private <T> String write(T source) throws IOException {
        Path file = folder.resolve("jaxb.xml");
        Jaxb.Formatter.of((Class<T>) source.getClass()).withFormatted(true).formatPath(source, file);
        return Files.readString(file);
    }

    private <T> T read(Class<T> type, String xml) throws IOException {
        Path file = folder.resolve("jaxb.xml");
        Files.writeString(file, xml);
        return Jaxb.Parser.of(type).parsePath(file);
    }

    // --- writing

    private void assertSameText(InformationSet source) throws IOException {
        assertThat(WorkspaceXml.toElement("informationSet", source).toXml("", NAMESPACE))
                .isEqualTo(write(toXml(source)));
    }

    @Test
    void writeValues() throws IOException {
        for (int type = 0; type < TYPES; type++) {
            for (int i = 0; i < 20; i++) {
                InformationSet source = new InformationSet();
                source.set("value", value(type));
                assertSameText(source);
            }
        }
    }

    /**
     * JAXB would write files that can't be read.
     */
    @Test
    void writeForbiddenCharacters() {
        InformationSet source = new InformationSet();
        source.set("value", "a\u0000\u0001\u000b\u001f\ufffe\uffffb");
        assertThat(WorkspaceXml.toElement("informationSet", source).toXml("", NAMESPACE))
                .contains("<string>ab</string>");
    }

    // --- writing and reading

    private static Document parse(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
    }

    private static String toText(Document document) throws Exception {
        StringWriter result = new StringWriter();
        TransformerFactory.newInstance().newTransformer().transform(new DOMSource(document), new StreamResult(result));
        return result.toString();
    }

    private static List<org.w3c.dom.Element> elements(org.w3c.dom.Element parent) {
        List<org.w3c.dom.Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof org.w3c.dom.Element element) {
                result.add(element);
            }
        }
        return result;
    }

    private static Map<String, Object> toNode(org.w3c.dom.Element source) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        for (int i = 0; i < source.getAttributes().getLength(); i++) {
            Node attribute = source.getAttributes().item(i);
            if (!attribute.getNodeName().startsWith("xmlns")) {
                attributes.put(attribute.getLocalName(), attribute.getNodeValue());
            }
        }
        List<org.w3c.dom.Element> children = elements(source);
        return Map.of(
                "tag",
                source.getLocalName(),
                "attributes",
                attributes,
                "children",
                children.stream().map(WorkspaceXmlTest::toNode).toList(),
                "text",
                children.isEmpty() ? source.getTextContent() : "");
    }

    private static final List<String> BOOLEANS = List.of("true", "false", "1", "0", " true ", "TRUE", ""),
            TEXTS =
                    List.of(
                            "",
                            " ",
                            "abc",
                            " 12 ",
                            "+5",
                            "-3",
                            "1e3",
                            "NaN",
                            "INF",
                            "Infinity",
                            "12.5",
                            "1 2 3",
                            "1 x 3",
                            "2000-01-01",
                            "january",
                            " Fixed ",
                            "1d",
                            ".5",
                            "99999999999");

    private String invalid(String oldValue) {
        return oneOf(oldValue.equals("true") || oldValue.equals("false") ? BOOLEANS : TEXTS);
    }

    /**
     * Damages the file, but it is still xml.
     */
    private String damage(String xml) throws Exception {
        Document document = parse(xml);
        List<org.w3c.dom.Element> all = new ArrayList<>(elements(document.getDocumentElement()));
        for (int i = 0; i < all.size(); i++) {
            all.addAll(elements(all.get(i)));
        }
        if (all.isEmpty()) {
            return xml;
        }
        org.w3c.dom.Element target = oneOf(all);
        switch (random.nextInt(6)) {
            case 0 -> target.getParentNode().removeChild(target);
            case 1 -> target.getParentNode().insertBefore(target.cloneNode(true), target);
            case 2 -> target.getParentNode().appendChild(target);
            case 3 -> document.renameNode(target, target.getNamespaceURI(), "unknown");
            case 4 -> {
                if (target.hasAttributes()
                        && !target.getAttributes().item(0).getNodeName().startsWith("xmlns")) {
                    Node attribute = target.getAttributes().item(0);
                    attribute.setNodeValue(invalid(attribute.getNodeValue()));
                }
            }
            default -> {
                if (elements(target).isEmpty()) {
                    target.setTextContent(invalid(target.getTextContent()));
                }
            }
        }
        return toText(document);
    }

    private <T> void assertSameContent(Class<T> type, String xml, Function<Element, T> reader) throws Exception {
        for (int i = 0; i < 6; i++) {
            String source = i == 0 ? xml : damage(xml);
            T expected;
            try {
                expected = read(type, source);
            } catch (IOException | IllegalArgumentException ex) {
                // the file can't be opened by the desktop application
                continue;
            }
            assertThat(reader.apply(Element.parse(toNode(parse(source).getDocumentElement()))))
                    .as(source)
                    .usingRecursiveComparison()
                    .withEqualsForType(Double::equals, Double.class)
                    // random on the desktop when they are both missing
                    .withEqualsForFields((a, b) -> orEmpty(a).equals(orEmpty(b)), "source", "identifier")
                    .withEqualsForFieldsMatchingRegexes(
                            (a, b) -> orEmpty(a).equals(orEmpty(b)), ".*\\.source", ".*\\.identifier")
                    .isEqualTo(expected);
        }
    }

    private static Object orEmpty(Object value) {
        return value == null ? "" : value;
    }

    @RepeatedTest(40)
    void informationSets(RepetitionInfo repetition) throws Exception {
        random = new Random(repetition.getCurrentRepetition());
        InformationSet source = information(4);
        assertSameText(source);
        assertSameContent(XmlInformationSet.class, write(toXml(source)), WorkspaceXml::informationSet);
    }

    @RepeatedTest(40)
    void calendars(RepetitionInfo repetition) throws Exception {
        random = new Random(repetition.getCurrentRepetition());
        CalendarManager source = calendars();
        String expected = write(toXml(source));
        assertThat(WorkspaceXml.toElement(source).toXml("", NAMESPACE)).isEqualTo(expected);
        assertSameContent(XmlCalendars.class, expected, WorkspaceXml::calendars);
    }

    @RepeatedTest(40)
    void variables(RepetitionInfo repetition) throws Exception {
        random = new Random(repetition.getCurrentRepetition());
        Map<String, Ts> source = variables();
        String expected = write(toXml(source));
        assertThat(WorkspaceXml.toElement(source).toXml("", NAMESPACE)).isEqualTo(expected);
        assertSameContent(XmlTsVariables.class, expected, WorkspaceXml::variables);
    }

    @RepeatedTest(20)
    void indexes(RepetitionInfo repetition) throws Exception {
        random = new Random(repetition.getCurrentRepetition());
        XmlGenericWorkspace source = index();
        String expected = write(source);
        Map<String, Object> read = Workspaces.readIndex(toNode(parse(expected).getDocumentElement()));
        assertThat(read.get("name")).isEqualTo(read(XmlGenericWorkspace.class, expected).name);
        assertThat(Workspaces.writeIndex((String) read.get("name"), (List<?>) read.get("items")))
                .containsEntry("xml", write(read(XmlGenericWorkspace.class, expected)));
    }
}
