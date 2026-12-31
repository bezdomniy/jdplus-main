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
import internal.toolkit.base.workspace.file.xml.util.XmlCalendars;
import internal.toolkit.base.workspace.file.xml.util.XmlTsVariables;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.xml.bind.JAXBContext;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.xml.information.XmlInformationSet;
import org.junit.jupiter.api.Test;

class WorkspaceXmlTest {

    private static final String METADATA =
            "/META-INF/native-image/eu.europa.ec.joinup.sat/jdplus-main-web-engine/reachability-metadata.json";

    /**
     * A class that is not declared would only fail in WebAssembly.
     */
    @Test
    void reflectionMetadata() throws Exception {
        Map<String, Map<?, ?>> declared = new TreeMap<>();
        try (InputStream file = WorkspaceXmlTest.class.getResourceAsStream(METADATA)) {
            Map<String, Object> content = Json.parseObject(new String(file.readAllBytes(), StandardCharsets.UTF_8));
            for (Object item : (List<?>) content.get("reflection")) {
                if (((Map<?, ?>) item).get("type") instanceof String type) {
                    declared.put(type, (Map<?, ?>) item);
                }
            }
        }
        Set<Class<?>> beans = beans();
        assertThat(beans).hasSizeGreaterThan(40);
        for (Class<?> bean : beans) {
            assertThat(declared).containsKey(bean.getName());
            assertThat(declared.get(bean.getName()).get("allDeclaredFields"))
                    .as(bean.getName())
                    .isEqualTo(true);
            if (!bean.isEnum()) {
                assertThat(declared.get(bean.getName()).get("allDeclaredConstructors"))
                        .as(bean.getName())
                        .isEqualTo(true);
            }
            for (Field field : bean.getDeclaredFields()) {
                if (field.getType().isArray() && !field.isSynthetic()) {
                    assertThat(declared).containsKey(field.getType().getTypeName());
                }
            }
        }
    }

    /**
     * @return the classes of JDemetra+ used by JAXB, including the inherited ones
     */
    private static Set<Class<?>> beans() throws Exception {
        String description = JAXBContext.newInstance(
                        XmlGenericWorkspace.class, XmlInformationSet.class, XmlCalendars.class, XmlTsVariables.class)
                .toString();
        Set<Class<?>> result = new LinkedHashSet<>();
        for (String line : description.lines().map(String::trim).toList()) {
            if (line.startsWith("jdplus.") || line.startsWith("internal.")) {
                result.add(Class.forName(line));
            }
        }
        return result;
    }

    /**
     * JAXB would write a file that can't be read.
     */
    @Test
    void forbiddenCharacters() {
        InformationSet source = new InformationSet();
        source.set("value", "a\u0000\u0001\u000b\u001f\ufffe\uffffb\t\u00e9");
        XmlInformationSet xml = new XmlInformationSet();
        xml.copy(source);
        assertThat(WorkspaceXml.INFORMATION_SET.format(xml)).contains("<string>ab\t\u00e9</string>");
    }
}
