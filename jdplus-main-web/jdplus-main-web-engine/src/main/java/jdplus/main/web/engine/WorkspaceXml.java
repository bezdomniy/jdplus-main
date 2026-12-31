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
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import jdplus.toolkit.base.api.data.Parameter;
import jdplus.toolkit.base.api.data.ParameterType;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.math.matrices.Matrix;
import jdplus.toolkit.base.api.processing.AlgorithmDescriptor;
import jdplus.toolkit.base.api.stats.StatisticalTest;
import jdplus.toolkit.base.api.timeseries.TimeSelector;
import jdplus.toolkit.base.api.timeseries.Ts;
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
import jdplus.toolkit.base.xml.information.XmlTsData;
import jdplus.toolkit.base.xml.information.XmlTsMoniker;
import jdplus.toolkit.base.xml.information.XmlTsUnit;
import jdplus.toolkit.base.xml.legacy.XmlEmptyElement;
import org.jspecify.annotations.Nullable;

/**
 * Converts the xml bindings of the desktop workspaces from and to xml without JAXB, which doesn't work in WebAssembly
 * and would considerably increase the size of the engine.
 */
@lombok.experimental.UtilityClass
class WorkspaceXml {

    /**
     * Element of an xml file; the files are parsed by the browser: {tag, attributes, children, text}
     */
    record Element(String tag, Map<?, ?> attributes, List<Element> children, String text) {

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
                    "");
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
            String indent = "    ".repeat(level);
            out.append(indent).append('<').append(prefix).append(tag).append(declaration);
            attributes.forEach((name, value) -> {
                if (value != null) {
                    out.append(' ').append(name).append("=\"");
                    escape(value.toString(), true, out);
                    out.append('"');
                }
            });
            if (children.isEmpty() && text.isEmpty()) {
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
                    case '\r' -> out.append("&#xD;");
                    case '\n', '\t' -> {
                        if (attribute) {
                            out.append("&#x").append(Integer.toHexString(c)).append(';');
                        } else {
                            out.append(c);
                        }
                    }
                    default -> {
                        // the other control characters are not allowed in xml
                        if (c >= 0x20) {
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

        @Nullable Element child(String tag) {
            return children.stream().filter(o -> o.tag.equals(tag)).findFirst().orElse(null);
        }

        <T> @Nullable T child(String tag, Function<Element, T> mapper) {
            Element child = child(tag);
            return child == null ? null : mapper.apply(child);
        }

        <T> T child(String tag, Function<Element, T> mapper, T defaultValue) {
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

        int integer() {
            return Integer.parseInt(text.trim());
        }

        double number() {
            return toDouble(text.trim());
        }

        double[] numbers() {
            return tokens().mapToDouble(WorkspaceXml::toDouble).toArray();
        }

        Stream<String> tokens() {
            return Arrays.stream(text.trim().split("\\s+")).filter(o -> !o.isEmpty());
        }
    }

    private static double toDouble(String text) {
        return switch (text) {
            case "INF" -> Double.POSITIVE_INFINITY;
            case "-INF" -> Double.NEGATIVE_INFINITY;
            default -> Double.parseDouble(text);
        };
    }

    private static boolean toBoolean(String text) {
        return switch (text.trim()) {
            case "true", "1" -> true;
            case "false", "0" -> false;
            default -> throw new IllegalArgumentException("Invalid boolean '" + text + "'");
        };
    }

    static XmlInformationSet informationSet(Element source) {
        XmlInformationSet result = new XmlInformationSet();
        result.item = source.children(
                "item",
                item -> new XmlInformation(
                        item.attribute("name"),
                        item.children().isEmpty()
                                ? null
                                : information(item.children().getFirst())),
                XmlInformation[]::new);
        if (result.item != null) {
            // ignored by the desktop application too
            result.item =
                    Arrays.stream(result.item).filter(WorkspaceXml::hasValue).toArray(XmlInformation[]::new);
        }
        return result;
    }

    private static boolean hasValue(XmlInformation item) {
        try {
            return item.toInformation() != null;
        } catch (Exception ex) {
            throw new IllegalArgumentException("Invalid item '" + item.name + "'", ex);
        }
    }

    private static Object information(Element source) {
        return switch (source.tag()) {
            case "boolean" -> toBoolean(source.text());
            case "double" -> source.number();
            case "integer" -> source.integer();
            case "string" -> source.text();
            case "integers" -> {
                XmlIntegers result = new XmlIntegers();
                result.items = source.child(
                        "Values", o -> o.tokens().mapToInt(Integer::parseInt).toArray());
                yield result;
            }
            case "doubles" -> {
                XmlDoubles result = new XmlDoubles();
                result.data = source.child("Values", Element::numbers);
                yield result;
            }
            case "strings" -> {
                XmlStrings result = new XmlStrings();
                result.items = source.child("items", Element::text);
                yield result;
            }
            case "subset" -> informationSet(source);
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
                result.nrows = Integer.parseInt(source.attribute("nrows"));
                result.ncolumns = Integer.parseInt(source.attribute("ncolumns"));
                result.data = source.child("data", Element::numbers);
                yield result;
            }
            default -> throw new IllegalArgumentException("Unsupported type of information '" + source.tag() + "'");
        };
    }

    private static XmlParameter parameter(Element source) {
        XmlParameter result = new XmlParameter();
        result.name = source.attribute("name");
        String type = source.attribute("type");
        result.type = type == null ? null : ParameterType.valueOf(type);
        result.value = source.child("value", Element::number);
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
        result.metaData = source.child("metaData", o -> {
            XmlMetaData metaData = new XmlMetaData();
            metaData.properties = o.children(
                    "property",
                    p -> {
                        XmlProperty property = new XmlProperty();
                        property.name = p.attribute("name");
                        property.value = p.attribute("value");
                        return property;
                    },
                    XmlProperty[]::new);
            return metaData;
        });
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
        XmlTsVariables result = new XmlTsVariables();
        result.name = source.attribute("name");
        result.vars = source.children().stream()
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
                    default -> throw new IllegalArgumentException("Unsupported variable '" + o.tag() + "'");
                })
                .toArray(XmlNamedObject[]::new);
        return result;
    }

    static XmlCalendars calendars(Element source) {
        XmlCalendars result = new XmlCalendars();
        result.calendars =
                source.children().stream().map(WorkspaceXml::calendar).toArray(AbstractXmlCalendar[]::new);
        return result;
    }

    private static AbstractXmlCalendar calendar(Element source) {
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
                            return item;
                        },
                        XmlWeightedItem[]::new);
                yield calendar;
            }
            default -> throw new IllegalArgumentException("Unsupported calendar '" + source.tag() + "'");
        };
        result.name = source.attribute("name");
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
                result.sday = day(child);
            }
        }
        return result;
    }

    private static AbstractXmlDay day(Element source) {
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
                day.ev = source.child("event", o -> DayEvent.valueOf(o.text()));
                day.offset = source.child("offset", Element::integer);
                day.julian = source.flag("julian");
                yield day;
            }
            case "singleDate" -> {
                XmlSingleDate day = new XmlSingleDate();
                day.date = source.child("date", Element::text);
                yield day;
            }
            default -> throw new IllegalArgumentException("Unsupported holiday '" + source.tag() + "'");
        };
        result.weight = source.child("weight", Element::number);
        return result;
    }

    static Element toElement(String tag, InformationSet source) {
        return new Element(
                tag,
                Map.of(),
                source.select(Object.class).stream()
                        .map(o -> Element.of("item", attributes("name", o.getName()), toElement(o.getValue())))
                        .toList(),
                "");
    }

    private static Element toElement(Object value) {
        return switch (value) {
            case Boolean o -> Element.ofValue("boolean", o);
            case Double o -> Element.ofValue("double", o);
            case Integer o -> Element.ofValue("integer", o);
            case String o -> Element.ofValue("string", o);
            case Enum<?> o -> Element.ofValue("string", o);
            case int[] o -> Element.of("integers", Element.ofValue("Values", o));
            case double[] o -> Element.of("doubles", Element.ofValue("Values", o));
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
            case Matrix o ->
                Element.of(
                        "matrix",
                        attributes("nrows", o.getRowsCount(), "ncolumns", o.getColumnsCount()),
                        Element.ofValue("data", o.toArray()));
            // must not be lost silently
            default ->
                throw new IllegalArgumentException(
                        "Unsupported type of information '" + value.getClass().getSimpleName() + "'");
        };
    }

    private static Element toElement(String tag, @Nullable Parameter source) {
        return source == null || source.getType() == ParameterType.Undefined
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
        boolean data = !source.getData().isEmpty();
        return Element.of(
                "ts",
                attributes("name", xml.name, "source", xml.source, "identifier", xml.identifier),
                // like the series that have not been loaded
                data ? Element.ofValue("freq", xml.freq) : null,
                data ? Element.ofValue("firstYear", xml.firstYear) : null,
                data ? Element.ofValue("firstPeriod", xml.firstPeriod) : null,
                data && xml.unit != null ? toElement("unit", xml.unit) : null,
                data ? Element.ofValue("start", xml.start) : null,
                data ? Element.ofValue("data", xml.data) : null,
                xml.metaData == null
                        ? null
                        : Element.of(
                                "metaData",
                                Arrays.stream(xml.metaData.properties)
                                        .map(o -> Element.of("property", attributes("name", o.name, "value", o.value)))
                                        .toArray(Element[]::new)));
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

    static Element toElement(@Nullable String group, Map<String, Ts> variables) {
        return new Element(
                "tsVariables",
                attributes("name", group),
                variables.entrySet().stream()
                        .map(entry -> {
                            Ts ts = entry.getValue();
                            boolean dynamic = ts.getMoniker().isProvided();
                            return Element.of(
                                    dynamic ? "dynamicTsVariable" : "tsVariable",
                                    attributes("name", entry.getKey()),
                                    ts.getData().isEmpty() ? null : toElement(ts.getData()),
                                    dynamic ? toElement(ts.getMoniker()) : null);
                        })
                        .toList(),
                "");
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
