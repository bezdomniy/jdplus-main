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

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;
import java.util.ServiceLoader;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.logging.Logger;

/**
 * Replacements applied by native-image to the parts of the desktop application that need a running NetBeans platform, and to those that
 * don't work in WebAssembly.
 */
final class Substitutions {

    private Substitutions() {
        // static class
    }
}

/**
 * Loads the services from the classpath instead of the modules system of NetBeans.
 */
@TargetClass(className = "jdplus.toolkit.desktop.plugin.util.NetBeansServiceBackend")
@SuppressWarnings({"rawtypes", "unchecked"})
final class Target_NetBeansServiceBackend {

    @Substitute
    public static Function lookupFactory() {
        return type -> ServiceLoader.load((Class<?>) type);
    }

    @Substitute
    public static Function lookupStreamer() {
        return backend -> (ServiceLoader<?>) backend;
    }

    @Substitute
    public static Consumer lookupReloader() {
        return backend -> ((ServiceLoader<?>) backend).reload();
    }

    @Substitute
    public Iterable apply(Class type) {
        return ServiceLoader.load(type);
    }
}

@TargetClass(className = "org.openide.util.Exceptions")
final class Target_Exceptions {

    @Substitute
    public static void printStackTrace(Throwable ex) {
        System.err.println(ex);
    }
}

/**
 * JAXB finds the name of the logger in the stack trace, which is empty in WebAssembly.
 */
@TargetClass(className = "com.sun.xml.bind.Util")
final class Target_Util {

    @Substitute
    public static Logger getClassLogger() {
        return Logger.getLogger("com.sun.xml.bind");
    }
}
