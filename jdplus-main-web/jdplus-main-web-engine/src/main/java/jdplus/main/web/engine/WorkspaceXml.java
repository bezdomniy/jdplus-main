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

import internal.toolkit.base.workspace.file.xml.util.AbstractXmlCalendar;
import internal.toolkit.base.workspace.file.xml.util.AbstractXmlDay;
import internal.toolkit.base.workspace.file.xml.util.XmlCalendars;
import internal.toolkit.base.workspace.file.xml.util.XmlChainedCalendar;
import internal.toolkit.base.workspace.file.xml.util.XmlCompositeCalendar;
import internal.toolkit.base.workspace.file.xml.util.XmlDynamicTsVariable;
import internal.toolkit.base.workspace.file.xml.util.XmlEasterRelatedDay;
import internal.toolkit.base.workspace.file.xml.util.XmlFixedDay;
import internal.toolkit.base.workspace.file.xml.util.XmlFixedWeekDay;
import internal.toolkit.base.workspace.file.xml.util.XmlNamedObject;
import internal.toolkit.base.workspace.file.xml.util.XmlNationalCalendar;
import internal.toolkit.base.workspace.file.xml.util.XmlSingleDate;
import internal.toolkit.base.workspace.file.xml.util.XmlSpecialCalendarDay;
import internal.toolkit.base.workspace.file.xml.util.XmlSpecialDayEvent;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariable;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariables;
import internal.toolkit.base.workspace.file.xml.util.XmlValidityPeriod;
import internal.toolkit.base.workspace.file.xml.util.XmlWeightedItem;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import jdplus.toolkit.base.api.data.Parameter;
import jdplus.toolkit.base.api.data.ParameterType;
import jdplus.toolkit.base.api.information.Information;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.processing.AlgorithmDescriptor;
import jdplus.toolkit.base.api.stats.StatisticalTest;
import jdplus.toolkit.base.api.timeseries.TimeSelector;
import jdplus.toolkit.base.api.timeseries.Ts;
import jdplus.toolkit.base.api.timeseries.TsCollection;
import jdplus.toolkit.base.api.timeseries.TsData;
import jdplus.toolkit.base.api.timeseries.TsMoniker;
import jdplus.toolkit.base.api.timeseries.TsUnit;
import jdplus.toolkit.base.api.timeseries.calendars.CalendarManager;
import jdplus.toolkit.base.api.timeseries.calendars.DayEvent;
import jdplus.toolkit.base.api.timeseries.regression.RegressionItem;
import jdplus.toolkit.base.xml.information.XmlAlgorithm;
import jdplus.toolkit.base.xml.information.XmlDoubles;
import jdplus.toolkit.base.xml.information.XmlInformation;
import jdplus.toolkit.base.xml.information.XmlInformationSet;
import jdplus.toolkit.base.xml.information.XmlIntegers;
import jdplus.toolkit.base.xml.information.XmlMatrix;
import jdplus.toolkit.base.xml.information.XmlMetaData;
import jdplus.toolkit.base.xml.information.XmlParameter;
import jdplus.toolkit.base.xml.information.XmlParameters;
import jdplus.toolkit.base.xml.information.XmlPeriodSelection;
import jdplus.toolkit.base.xml.information.XmlPeriodSelectionBetween;
import jdplus.toolkit.base.xml.information.XmlPeriodSelectionExcluding;
import jdplus.toolkit.base.xml.information.XmlProperty;
import jdplus.toolkit.base.xml.information.XmlRegItem;
import jdplus.toolkit.base.xml.information.XmlStatisticalTest;
import jdplus.toolkit.base.xml.information.XmlStrings;
import jdplus.toolkit.base.xml.information.XmlTs;
import jdplus.toolkit.base.xml.information.XmlTsCollection;
import jdplus.toolkit.base.xml.information.XmlTsData;
import jdplus.toolkit.base.xml.information.XmlTsMoniker;
import jdplus.toolkit.base.xml.information.XmlTsUnit;
import jdplus.toolkit.base.xml.legacy.XmlEmptyElement;
import org.jspecify.annotations.Nullable;

/**
 * Converts the xml bindings of the desktop workspaces from and to xml without JAXB, which doesn't work in WebAssembly
 * and would considerably increase the size of the engine.
 * <p>
 * The desktop application uses JAXB, so the same files must be written, and the same content must be read, even from
 * the files that are not valid: JAXB ignores what is unknown or can't be parsed.
 */
@lombok.experimental.UtilityClass
class WorkspaceXml {

    /**
     * Element of an xml file; the files are parsed by the browser: {tag, attributes, children, text}
     *
     * @param text null if the element can't have a text
     */
    record Element(
            String tag,
            Map<?, ?> attributes,
            List<Element> children,
            @Nullable String text) {

        static Element parse(Object source) {
            Map<?, ?> node = (Map<?, ?>) source;
            return new Element(
                    (String) node.get("tag"),
                    node.get("attributes") instanceof Map<?, ?> map ? map : Map.of(),
                    node.get("children") instanceof List<?> list
                            ? list.stream().map(Element::parse).toList()
                            : List.of(),
                    node.get("text") instanceof String s ? s : "");
        }

        static Element of(String tag, Map<String, ?> attributes, @Nullable Element... children) {
            return new Element(
                    tag,
                    attributes,
                    Arrays.stream(children).filter(Objects::nonNull).toList(),
                    null);
        }

        static Element of(String tag, @Nullable Element... children) {
            return of(tag, Map.of(), children);
        }

        /**
         * @return null if there is no value, like JAXB
         */
        static @Nullable Element ofValue(String tag, @Nullable Object value) {
            return value == null ? null : new Element(tag, Map.of(), List.of(), WorkspaceXml.toText(value));
        }

        /**
         * @param namespace declaration of the namespace of all the elements
         */
        String toXml(String prefix, String namespace) {
            StringBuilder result = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n");
            write(result, 0, prefix, " " + namespace);
            return result.toString();
        }

        private void write(StringBuilder out, int level, String prefix, String declaration) {
            // JAXB starts again from the left every 8 levels
            String indent = "    ".repeat(level % 8);
            out.append(indent).append('<').append(prefix).append(tag).append(declaration);
            attributes.forEach((name, value) -> {
                if (value != null) {
                    out.append(' ').append(name).append("=\"");
                    escape(value.toString(), true, out);
                    out.append('"');
                }
            });
            if (children.isEmpty() && text == null) {
                out.append("/>\n");
                return;
            }
            out.append('>');
            if (children.isEmpty()) {
                escape(text, false, out);
            } else {
                out.append('\n');
                children.forEach(child -> child.write(out, level + 1, prefix, ""));
                out.append(indent);
            }
            out.append("</").append(prefix).append(tag).append(">\n");
        }

        private static void escape(String value, boolean attribute, StringBuilder out) {
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                switch (c) {
                    case '&' -> out.append("&amp;");
                    case '<' -> out.append("&lt;");
                    case '>' -> out.append("&gt;");
                    case '"' -> out.append(attribute ? "&quot;" : "\"");
                    case '\r' -> out.append("&#13;");
                    case '\n' -> out.append(attribute ? "&#10;" : "\n");
                    default -> {
                        // the other control characters are not allowed in xml: nobody could read the file
                        if (c >= 0x20 && c < 0xFFFE || c == '\t') {
                            out.append(c);
                        }
                    }
                }
            }
        }

        @Nullable String attribute(String name) {
            return (String) attributes.get(name);
        }

        @Nullable Boolean flag(String name) {
            String value = attribute(name);
            return value == null ? null : toBoolean(value);
        }

        /**
         * @return the last valid value, like JAXB
         */
        <T> @Nullable T child(String tag, Function<Element, @Nullable T> mapper) {
            T result = null;
            for (Element child : children) {
                if (child.tag.equals(tag)) {
                    T value = mapper.apply(child);
                    result = value == null ? result : value;
                }
            }
            return result;
        }

        <T> T child(String tag, Function<Element, @Nullable T> mapper, T defaultValue) {
            T result = child(tag, mapper);
            return result == null ? defaultValue : result;
        }

        /**
         * @return null if there is no such child, like JAXB
         */
        <T> T @Nullable [] children(String tag, Function<Element, T> mapper, IntFunction<T[]> factory) {
            T[] result =
                    children.stream().filter(o -> o.tag.equals(tag)).map(mapper).toArray(factory);
            return result.length == 0 ? null : result;
        }

        @Nullable Integer integer() {
            return toInteger(text);
        }

        @Nullable Double number() {
            return toDouble(text);
        }

        int @Nullable [] integers() {
            Integer[] result = tokens().map(WorkspaceXml::toInteger).toArray(Integer[]::new);
            return Arrays.asList(result).contains(null)
                    ? null
                    : Arrays.stream(result).mapToInt(o -> o).toArray();
        }

        double @Nullable [] numbers() {
            Double[] result = tokens().map(WorkspaceXml::toDouble).toArray(Double[]::new);
            return Arrays.asList(result).contains(null)
                    ? null
                    : Arrays.stream(result).mapToDouble(o -> o).toArray();
        }

        private Stream<String> tokens() {
            return Arrays.stream(text.trim().split("\\s+")).filter(o -> !o.isEmpty());
        }
    }

    /**
     * @return null if the text is not valid
     */
    private static @Nullable Integer toInteger(String text) {
        int result = 0, sign = 1;
        for (char c : text.toCharArray()) {
            if (c >= '0' && c <= '9') {
                result = result * 10 + (c - '0');
            } else if (c == '-') {
                sign = -1;
            } else if (c != '+' && !Character.isWhitespace(c)) {
                return null;
            }
        }
        return sign * result;
    }

    /**
     * @return null if the text is not valid
     */
    private static @Nullable Double toDouble(String text) {
        String value = text.trim();
        return switch (value) {
            case "NaN" -> Double.NaN;
            case "INF" -> Double.POSITIVE_INFINITY;
            case "-INF" -> Double.NEGATIVE_INFINITY;
            default -> {
                // Java accepts other forms, like "Infinity" or "1d"
                if (!value.matches("[0-9.+-]|[0-9.+-].*[0-9.+-]")) {
                    yield null;
                }
                try {
                    yield Double.valueOf(value);
                } catch (NumberFormatException ex) {
                    yield null;
                }
            }
        };
    }

    /**
     * @return null if the text is not valid
     */
    private static @Nullable Boolean toBoolean(String text) {
        return switch (text.trim()) {
            case "true", "1" -> Boolean.TRUE;
            case "false", "0" -> Boolean.FALSE;
            default -> null;
        };
    }

    private static <E extends Enum<E>> @Nullable E toEnum(Class<E> type, @Nullable String text) {
        return text == null
                ? null
                : Arrays.stream(type.getEnumConstants())
                        .filter(o -> o.name().equals(text.trim()))
                        .findFirst()
                        .orElse(null);
    }

    private static void checkRoot(Element source, String tag) {
        if (!source.tag().equals(tag)) {
            throw new IllegalArgumentException("Unexpected element '" + source.tag() + "' instead of '" + tag + "'");
        }
    }

    static XmlInformationSet informationSet(Element source) {
        checkRoot(source, "informationSet");
        return subset(source);
    }

    private static XmlInformationSet subset(Element source) {
        XmlInformationSet result = new XmlInformationSet();
        result.item = source.children(
                "item",
                item -> new XmlInformation(
                        item.attribute("name"),
                        item.children().stream()
                                .filter(o -> INFORMATION_TAGS.contains(o.tag()))
                                .reduce((first, second) -> second)
                                .map(WorkspaceXml::information)
                                .orElse(null)),
                XmlInformation[]::new);
        return result;
    }

    private static final Set<String> INFORMATION_TAGS = Set.of(
            "boolean",
            "double",
            "integer",
            "string",
            "integers",
            "doubles",
            "booleans",
            "strings",
            "subset",
            "method",
            "tsdata",
            "moniker",
            "ts",
            "tsunit",
            "tscollection",
            "span",
            "test",
            "regitem",
            "param",
            "params",
            "matrix");

    private static @Nullable Object information(Element source) {
        return switch (source.tag()) {
            case "boolean" -> toBoolean(source.text());
            case "double" -> source.number();
            case "integer" -> source.integer();
            case "string" -> source.text();
            case "integers" -> {
                XmlIntegers result = new XmlIntegers();
                result.items = source.child("Values", Element::integers);
                yield result;
            }
            case "doubles" -> {
                XmlDoubles result = new XmlDoubles();
                result.data = source.child("Values", Element::numbers);
                yield result;
            }
            case "booleans" -> {
                Boolean[] items = source.children("item", o -> toBoolean(o.text()), Boolean[]::new);
                boolean[] result = new boolean[items == null ? 0 : items.length];
                for (int i = 0; i < result.length; i++) {
                    result[i] = items[i];
                }
                yield result;
            }
            case "strings" -> {
                XmlStrings result = new XmlStrings();
                result.items = source.child("items", Element::text);
                yield result;
            }
            case "subset" -> subset(source);
            case "method" -> {
                XmlAlgorithm result = new XmlAlgorithm();
                result.version = source.attribute("version");
                result.name = source.child("name", Element::text);
                result.family = source.child("family", Element::text);
                yield result;
            }
            case "tsdata" -> tsData(source);
            case "moniker" -> moniker(source);
            case "ts" -> ts(source);
            case "tsunit" -> unit(source);
            case "tscollection" -> {
                XmlTsCollection result = new XmlTsCollection();
                result.metadata = source.child("metadata", WorkspaceXml::metaData);
                result.tslist = source.child("data", o -> {
                    XmlTs[] items = o.children("ts", WorkspaceXml::ts, XmlTs[]::new);
                    return items == null ? new XmlTs[0] : items;
                });
                result.name = source.attribute("name");
                result.source = source.attribute("source");
                result.identifier = source.attribute("identifier");
                yield result;
            }
            case "span" -> span(source);
            case "test" -> {
                XmlStatisticalTest result = new XmlStatisticalTest();
                result.description = source.child("Description", Element::text);
                result.value = source.child("Value", Element::number, 0d);
                result.pvalue = source.child("PValue", Element::number, 0d);
                yield result;
            }
            case "regitem" -> {
                XmlRegItem result = new XmlRegItem();
                result.description = source.child("description", Element::text);
                result.coefficient = source.child("coefficient", Element::number, 0d);
                result.stderror = source.child("stderror", Element::number, 0d);
                result.pvalue = source.child("pvalue", Element::number, 0d);
                yield result;
            }
            case "param" -> parameter(source);
            case "params" -> {
                XmlParameters result = new XmlParameters();
                result.parameters = source.children("coef", WorkspaceXml::parameter, XmlParameter[]::new);
                yield result;
            }
            case "matrix" -> {
                XmlMatrix result = new XmlMatrix();
                result.nrows = size(source.attribute("nrows"));
                result.ncolumns = size(source.attribute("ncolumns"));
                result.data = source.child("data", Element::numbers);
                yield result;
            }
            default -> throw new IllegalArgumentException("Unsupported type of information '" + source.tag() + "'");
        };
    }

    private static int size(@Nullable String text) {
        Integer result = text == null ? null : toInteger(text);
        return result == null ? 0 : result;
    }

    private static XmlParameter parameter(Element source) {
        XmlParameter result = new XmlParameter();
        result.name = source.attribute("name");
        result.type = toEnum(ParameterType.class, source.attribute("type"));
        result.value = source.child("value", Element::number);
        result.stde = source.child("stde", Element::number);
        result.tstat = source.child("tstat", Element::number);
        return result;
    }

    private static XmlPeriodSelection span(Element source) {
        XmlPeriodSelection result = new XmlPeriodSelection();
        result.all = source.child("all", o -> new XmlEmptyElement());
        result.none = source.child("none", o -> new XmlEmptyElement());
        result.from = source.child("from", Element::text);
        result.to = source.child("to", Element::text);
        result.first = source.child("first", Element::text);
        result.last = source.child("last", Element::text);
        result.excluding = source.child("excluding", o -> {
            XmlPeriodSelectionExcluding excluding = new XmlPeriodSelectionExcluding();
            excluding.nfirst = o.child("nfirst", Element::integer, 0);
            excluding.nlast = o.child("nlast", Element::integer, 0);
            return excluding;
        });
        result.between = source.child("between", o -> {
            XmlPeriodSelectionBetween between = new XmlPeriodSelectionBetween();
            between.start = o.child("start", Element::text);
            between.end = o.child("end", Element::text);
            return between;
        });
        return result;
    }

    private static XmlTs ts(Element source) {
        XmlTs result = new XmlTs();
        result.freq = source.child("freq", Element::integer);
        result.firstYear = source.child("firstYear", Element::integer);
        result.firstPeriod = source.child("firstPeriod", Element::integer);
        result.unit = source.child("unit", WorkspaceXml::unit);
        result.start = source.child("start", Element::text);
        result.data = source.child("data", Element::numbers);
        result.metaData = source.child("metaData", WorkspaceXml::metaData);
        result.name = source.attribute("name");
        result.source = source.attribute("source");
        result.identifier = source.attribute("identifier");
        if (result.source == null && result.identifier == null) {
            // no random identifier
            result.source = "";
            result.identifier = "";
        }
        return result;
    }

    private static XmlMetaData metaData(Element source) {
        XmlMetaData result = new XmlMetaData();
        result.properties = source.children(
                "property",
                o -> {
                    XmlProperty property = new XmlProperty();
                    property.name = o.attribute("name");
                    property.value = o.attribute("value");
                    return property;
                },
                XmlProperty[]::new);
        return result;
    }

    private static XmlTsData tsData(Element source) {
        XmlTsData result = new XmlTsData();
        result.freq = source.child("freq", Element::integer);
        result.firstYear = source.child("firstYear", Element::integer);
        result.firstPeriod = source.child("firstPeriod", Element::integer);
        result.unit = source.child("unit", WorkspaceXml::unit);
        result.start = source.child("start", Element::text);
        result.data = source.child("data", Element::numbers);
        result.name = source.attribute("name");
        return result;
    }

    private static XmlTsUnit unit(Element source) {
        XmlTsUnit result = new XmlTsUnit();
        result.unit = source.child("unit", Element::text);
        result.amount = source.child("amount", Element::integer, 0);
        return result;
    }

    private static XmlTsMoniker moniker(Element source) {
        XmlTsMoniker result = new XmlTsMoniker();
        result.source = source.child("source", Element::text);
        result.id = source.child("id", Element::text);
        return result;
    }

    static XmlTsVariables variables(Element source) {
        checkRoot(source, "tsVariables");
        XmlTsVariables result = new XmlTsVariables();
        result.name = source.attribute("name");
        XmlNamedObject[] variables = source.children().stream()
                .map(o -> switch (o.tag()) {
                    case "tsVariable" -> {
                        XmlTsVariable variable = new XmlTsVariable();
                        variable.name = o.attribute("name");
                        variable.tsdata = o.child("tsdata", WorkspaceXml::tsData);
                        yield variable;
                    }
                    case "dynamicTsVariable" -> {
                        XmlDynamicTsVariable variable = new XmlDynamicTsVariable();
                        variable.name = o.attribute("name");
                        variable.tsdata = o.child("tsdata", WorkspaceXml::tsData);
                        variable.moniker = o.child("moniker", WorkspaceXml::moniker);
                        yield variable;
                    }
                    default -> null;
                })
                .filter(Objects::nonNull)
                .toArray(XmlNamedObject[]::new);
        result.vars = variables.length == 0 ? null : variables;
        return result;
    }

    static XmlCalendars calendars(Element source) {
        checkRoot(source, "calendars");
        XmlCalendars result = new XmlCalendars();
        AbstractXmlCalendar[] calendars = source.children().stream()
                .map(WorkspaceXml::calendar)
                .filter(Objects::nonNull)
                .toArray(AbstractXmlCalendar[]::new);
        result.calendars = calendars.length == 0 ? null : calendars;
        return result;
    }

    private static @Nullable AbstractXmlCalendar calendar(Element source) {
        AbstractXmlCalendar result = switch (source.tag()) {
            case "nationalCalendar" -> {
                XmlNationalCalendar calendar = new XmlNationalCalendar();
                calendar.meancorrection = source.flag("meancorrection");
                calendar.julianCal = source.flag("julianCal");
                calendar.sd = source.children("specialDayEvent", WorkspaceXml::event, XmlSpecialDayEvent[]::new);
                yield calendar;
            }
            case "chainedCalendar" -> {
                XmlChainedCalendar calendar = new XmlChainedCalendar();
                calendar.startCalendar = source.child("startCalendar", Element::text);
                calendar.endCalendar = source.child("endCalendar", Element::text);
                calendar.calendarBreak = source.child("calendarBreak", Element::text);
                yield calendar;
            }
            case "compositeCalendar" -> {
                XmlCompositeCalendar calendar = new XmlCompositeCalendar();
                calendar.wcalendars = source.children(
                        "wCalendar",
                        o -> {
                            XmlWeightedItem item = new XmlWeightedItem();
                            item.item = o.child("item", Element::text);
                            item.weight = o.child("weight", Element::number, 0d);
                            item.reference = o.attribute("ref");
                            return item;
                        },
                        XmlWeightedItem[]::new);
                yield calendar;
            }
            default -> null;
        };
        if (result != null) {
            result.name = source.attribute("name");
        }
        return result;
    }

    private static XmlSpecialDayEvent event(Element source) {
        XmlSpecialDayEvent result = new XmlSpecialDayEvent();
        for (Element child : source.children()) {
            if (child.tag().equals("validityperiod")) {
                result.validityperiod = new XmlValidityPeriod();
                result.validityperiod.start = child.attribute("start");
                result.validityperiod.end = child.attribute("end");
            } else {
                AbstractXmlDay day = day(child);
                result.sday = day == null ? result.sday : day;
            }
        }
        return result;
    }

    private static @Nullable AbstractXmlDay day(Element source) {
        AbstractXmlDay result = switch (source.tag()) {
            case "fixedDay" -> {
                XmlFixedDay day = new XmlFixedDay();
                day.month = source.child("month", Element::text);
                day.day = source.child("day", Element::integer, 0);
                yield day;
            }
            case "fixedWeekDay" -> {
                XmlFixedWeekDay day = new XmlFixedWeekDay();
                day.month = source.child("month", Element::text);
                day.dayOfWeek = source.child("dayOfWeek", Element::text);
                day.place = source.child("place", Element::integer, 0);
                yield day;
            }
            case "easterRelatedDay" -> {
                XmlEasterRelatedDay day = new XmlEasterRelatedDay();
                day.offset = source.child("offset", Element::integer);
                day.julian = source.flag("julian");
                yield day;
            }
            case "specialCalendarDay" -> {
                XmlSpecialCalendarDay day = new XmlSpecialCalendarDay();
                day.ev = source.child("event", o -> toEnum(DayEvent.class, o.text()));
                day.offset = source.child("offset", Element::integer);
                day.julian = source.flag("julian");
                yield day;
            }
            case "singleDate" -> {
                XmlSingleDate day = new XmlSingleDate();
                day.date = source.child("date", Element::text);
                yield day;
            }
            default -> null;
        };
        if (result != null) {
            result.weight = source.child("weight", Element::number);
        }
        return result;
    }

    static Element toElement(String tag, InformationSet source) {
        return new Element(
                tag,
                Map.of(),
                source.select(Object.class).stream()
                        .map(WorkspaceXml::toItem)
                        .filter(Objects::nonNull)
                        .toList(),
                null);
    }

    private static @Nullable Element toItem(Information<Object> source) {
        Map<String, Object> attributes = attributes("name", source.getName());
        if (source.getValue() instanceof Parameter[] parameters
                && Arrays.asList(parameters).contains(null)) {
            return Element.of("item", attributes);
        }
        Element value = toElement(source.getValue());
        return value == null ? null : Element.of("item", attributes, value);
    }

    /**
     * @return null for the types that the desktop application doesn't write
     */
    private static @Nullable Element toElement(Object value) {
        return switch (value) {
            case Boolean o -> Element.ofValue("boolean", o);
            case Double o -> Element.ofValue("double", o);
            case Integer o -> Element.ofValue("integer", o);
            case String o -> Element.ofValue("string", o);
            case Enum<?> o when o.getClass().isEnum() -> Element.ofValue("string", o);
            case int[] o -> Element.of("integers", Element.ofValue("Values", o));
            case double[] o -> Element.of("doubles", Element.ofValue("Values", o));
            case boolean[] o -> {
                Element[] items = new Element[o.length];
                for (int i = 0; i < o.length; i++) {
                    // the only elements without namespace
                    items[i] = new Element(
                            "item", attributes("xmlns:ns2", "ec/tss.core", "xmlns", ""), List.of(), toText(o[i]));
                }
                yield Element.of("booleans", items);
            }
            case String[] o ->
                Element.of("strings", o.length == 0 ? null : Element.ofValue("items", String.join(" ", o)));
            case InformationSet o -> toElement("subset", o);
            case AlgorithmDescriptor o ->
                Element.of(
                        "method",
                        attributes("version", o.getVersion()),
                        Element.ofValue("name", o.getName()),
                        Element.ofValue("family", o.getFamily()));
            case TsData o -> toElement(o);
            case Ts o -> toElement(o);
            case TsCollection o -> toElement(o);
            case TsMoniker o -> toElement(o);
            case TsUnit o -> toElement("tsunit", o);
            case TimeSelector o -> toElement(o);
            case StatisticalTest o ->
                Element.of(
                        "test",
                        Element.ofValue("Description", o.getDescription()),
                        Element.ofValue("Value", o.getValue()),
                        Element.ofValue("PValue", o.getPvalue()));
            case RegressionItem o ->
                Element.of(
                        "regitem",
                        Element.ofValue("description", o.getDescription()),
                        Element.ofValue("coefficient", o.getCoefficient()),
                        Element.ofValue("stderror", o.getStdError()),
                        Element.ofValue("pvalue", o.getPvalue()));
            case Parameter o -> toElement("param", o);
            case Parameter[] o ->
                Element.of(
                        "params",
                        Arrays.stream(o).map(p -> toElement("coef", p)).toArray(Element[]::new));
            default -> null;
        };
    }

    private static Element toElement(String tag, Parameter source) {
        return source.getType() == ParameterType.Undefined
                ? Element.of(tag)
                : Element.of(tag, attributes("type", source.getType()), Element.ofValue("value", source.getValue()));
    }

    private static Element toElement(TimeSelector source) {
        XmlPeriodSelection xml = new XmlPeriodSelection();
        xml.copy(source);
        return Element.of(
                "span",
                xml.all == null ? null : Element.of("all"),
                xml.none == null ? null : Element.of("none"),
                Element.ofValue("from", xml.from),
                Element.ofValue("to", xml.to),
                Element.ofValue("first", xml.first),
                Element.ofValue("last", xml.last),
                xml.excluding == null
                        ? null
                        : Element.of(
                                "excluding",
                                Element.ofValue("nfirst", xml.excluding.nfirst),
                                Element.ofValue("nlast", xml.excluding.nlast)),
                xml.between == null
                        ? null
                        : Element.of(
                                "between",
                                Element.ofValue("start", xml.between.start),
                                Element.ofValue("end", xml.between.end)));
    }

    private static Element toElement(Ts source) {
        XmlTs xml = new XmlTs();
        xml.copy(source);
        return Element.of(
                "ts",
                attributes("name", xml.name, "source", xml.source, "identifier", xml.identifier),
                Element.ofValue("freq", xml.freq),
                Element.ofValue("firstYear", xml.firstYear),
                Element.ofValue("firstPeriod", xml.firstPeriod),
                xml.unit == null ? null : toElement("unit", xml.unit),
                Element.ofValue("start", xml.start),
                Element.ofValue("data", xml.data),
                xml.metaData == null ? null : toElement("metaData", xml.metaData));
    }

    private static Element toElement(TsCollection source) {
        XmlMetaData metaData = new XmlMetaData();
        metaData.copy(source.getMeta());
        return Element.of(
                "tscollection",
                attributes(
                        "name",
                        source.getName(),
                        "source",
                        source.getMoniker().getSource(),
                        "identifier",
                        source.getMoniker().getId()),
                metaData.properties == null ? null : toElement("metadata", metaData),
                source.getItems().isEmpty()
                        ? null
                        : Element.of(
                                "data",
                                source.getItems().stream()
                                        .map(WorkspaceXml::toElement)
                                        .toArray(Element[]::new)));
    }

    private static Element toElement(String tag, XmlMetaData xml) {
        return Element.of(
                tag,
                Arrays.stream(xml.properties)
                        .map(o -> Element.of("property", attributes("name", o.name, "value", o.value)))
                        .toArray(Element[]::new));
    }

    private static Element toElement(TsData source) {
        XmlTsData xml = new XmlTsData();
        xml.copy(source);
        return Element.of(
                "tsdata",
                Element.ofValue("freq", xml.freq),
                Element.ofValue("firstYear", xml.firstYear),
                Element.ofValue("firstPeriod", xml.firstPeriod),
                xml.unit == null ? null : toElement("unit", xml.unit),
                Element.ofValue("start", xml.start),
                Element.ofValue("data", xml.data));
    }

    private static Element toElement(String tag, TsUnit source) {
        XmlTsUnit xml = new XmlTsUnit();
        xml.copy(source);
        return toElement(tag, xml);
    }

    private static Element toElement(String tag, XmlTsUnit xml) {
        return Element.of(tag, Element.ofValue("unit", xml.unit), Element.ofValue("amount", xml.amount));
    }

    private static Element toElement(TsMoniker source) {
        return Element.of(
                "moniker", Element.ofValue("source", source.getSource()), Element.ofValue("id", source.getId()));
    }

    static Element toElement(Map<String, Ts> variables) {
        return new Element(
                "tsVariables",
                Map.of(),
                variables.entrySet().stream()
                        .map(entry -> {
                            Ts ts = entry.getValue();
                            boolean dynamic = ts.getMoniker().isProvided();
                            return Element.of(
                                    dynamic ? "dynamicTsVariable" : "tsVariable",
                                    attributes("name", entry.getKey()),
                                    toElement(ts.getData()),
                                    dynamic ? toElement(ts.getMoniker()) : null);
                        })
                        .toList(),
                null);
    }

    static Element toElement(CalendarManager source) {
        XmlCalendars xml = new XmlCalendars();
        xml.copy(source);
        return Element.of(
                "calendars",
                Arrays.stream(xml.calendars).map(WorkspaceXml::toElement).toArray(Element[]::new));
    }

    private static Element toElement(AbstractXmlCalendar source) {
        return switch (source) {
            case XmlNationalCalendar o ->
                Element.of(
                        "nationalCalendar",
                        attributes("meancorrection", o.meancorrection, "julianCal", o.julianCal, "name", o.name),
                        o.sd == null
                                ? new Element[0]
                                : Arrays.stream(o.sd)
                                        .map(WorkspaceXml::toElement)
                                        .toArray(Element[]::new));
            case XmlChainedCalendar o ->
                Element.of(
                        "chainedCalendar",
                        attributes("name", o.name),
                        Element.ofValue("startCalendar", o.startCalendar),
                        Element.ofValue("endCalendar", o.endCalendar),
                        Element.ofValue("calendarBreak", o.calendarBreak));
            case XmlCompositeCalendar o ->
                Element.of(
                        "compositeCalendar",
                        attributes("name", o.name),
                        o.wcalendars == null
                                ? new Element[0]
                                : Arrays.stream(o.wcalendars)
                                        .map(item -> Element.of(
                                                "wCalendar",
                                                Element.ofValue("item", item.item),
                                                Element.ofValue("weight", item.weight)))
                                        .toArray(Element[]::new));
            default -> throw new IllegalArgumentException("Unsupported calendar '" + source.name + "'");
        };
    }

    private static Element toElement(XmlSpecialDayEvent source) {
        return Element.of(
                "specialDayEvent",
                toElement(source.sday),
                source.validityperiod == null
                        ? null
                        : Element.of(
                                "validityperiod",
                                attributes("start", source.validityperiod.start, "end", source.validityperiod.end)));
    }

    private static Element toElement(AbstractXmlDay source) {
        Element weight = Element.ofValue("weight", source.weight);
        return switch (source) {
            case XmlFixedDay o ->
                Element.of("fixedDay", weight, Element.ofValue("month", o.month), Element.ofValue("day", o.day));
            case XmlFixedWeekDay o ->
                Element.of(
                        "fixedWeekDay",
                        weight,
                        Element.ofValue("month", o.month),
                        Element.ofValue("dayOfWeek", o.dayOfWeek),
                        Element.ofValue("place", o.place));
            case XmlEasterRelatedDay o ->
                Element.of(
                        "easterRelatedDay",
                        attributes("julian", o.julian),
                        weight,
                        Element.ofValue("offset", o.offset));
            case XmlSpecialCalendarDay o ->
                Element.of(
                        "specialCalendarDay",
                        attributes("julian", o.julian),
                        weight,
                        Element.ofValue("event", o.ev),
                        Element.ofValue("offset", o.offset));
            case XmlSingleDate o -> Element.of("singleDate", weight, Element.ofValue("date", o.date));
            default -> throw new IllegalArgumentException("Unsupported holiday");
        };
    }

    static Map<String, Object> attributes(@Nullable Object... keyValues) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            if (keyValues[i + 1] != null) {
                result.put((String) keyValues[i], keyValues[i + 1]);
            }
        }
        return result;
    }

    private static String toText(Object value) {
        return switch (value) {
            case Double o when o == Double.POSITIVE_INFINITY -> "INF";
            case Double o when o == Double.NEGATIVE_INFINITY -> "-INF";
            case double[] o -> Arrays.stream(o).mapToObj(WorkspaceXml::toText).collect(Collectors.joining(" "));
            case int[] o -> Arrays.stream(o).mapToObj(String::valueOf).collect(Collectors.joining(" "));
            default -> value.toString();
        };
    }
}
