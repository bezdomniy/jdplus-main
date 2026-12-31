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
import internal.toolkit.base.workspace.file.xml.util.XmlCalendars;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariables;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import javax.xml.bind.JAXBContext;
import javax.xml.bind.JAXBException;
import javax.xml.bind.Unmarshaller;
import jdplus.toolkit.base.xml.information.XmlInformationSet;
import jdplus.toolkit.base.xml.information.XmlTs;
import nbbrd.io.xml.Xml;
import nbbrd.io.xml.bind.Jaxb;

/**
 * Reads and writes a type of xml file with JAXB, as the desktop application does.
 * <p>
 * JAXB uses reflection: native-image must know its classes, which are listed in <code>reachability-metadata.json</code>.
 */
record WorkspaceXml<T>(Xml.Parser<T> parser, Xml.Formatter<T> formatter) {

    static final WorkspaceXml<XmlGenericWorkspace> INDEX = of(XmlGenericWorkspace.class);
    static final WorkspaceXml<XmlInformationSet> INFORMATION_SET = of(XmlInformationSet.class);
    static final WorkspaceXml<XmlCalendars> CALENDARS = of(XmlCalendars.class);
    static final WorkspaceXml<XmlTsVariables> VARIABLES = of(XmlTsVariables.class);

    private static <T> WorkspaceXml<T> of(Class<T> type) {
        try {
            JAXBContext context = JAXBContext.newInstance(type);
            Jaxb.Parser<T> parser = Jaxb.Parser.of(context);
            Jaxb.Formatter<T> formatter = Jaxb.Formatter.of(context);
            return new WorkspaceXml<>(
                    parser.withFactory(() -> newUnmarshaller(context)), formatter.withFormatted(true));
        } catch (JAXBException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static Unmarshaller newUnmarshaller(JAXBContext context) throws IOException {
        try {
            Unmarshaller result = context.createUnmarshaller();
            result.setListener(new IdentifierListener());
            return result;
        } catch (JAXBException ex) {
            throw new IOException(ex);
        }
    }

    /**
     * The series without identifier would get a random one: a file must have the same content each time it is read.
     */
    private static final class IdentifierListener extends Unmarshaller.Listener {

        @Override
        public void afterUnmarshal(Object target, Object parent) {
            if (target instanceof XmlTs ts && ts.source == null && ts.identifier == null) {
                ts.source = "";
                ts.identifier = "";
            }
        }
    }

    /**
     * @param file bytes of the file, in base 64
     */
    T parse(String file) {
        try {
            return parser.parseStream(
                    new ByteArrayInputStream(Base64.getDecoder().decode(file)));
        } catch (IOException ex) {
            throw new IllegalArgumentException("the content of the file is not valid", ex);
        }
    }

    /**
     * The characters that are forbidden in xml are removed: JAXB writes them, but nothing can read the file afterwards.
     */
    String format(T source) {
        ByteArrayOutputStream result = new ByteArrayOutputStream();
        try {
            formatter.formatStream(source, result, StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return result.toString(StandardCharsets.UTF_8)
                .replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F\\uFFFE\\uFFFF]", "");
    }
}
