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

import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;
import jdplus.toolkit.base.api.information.InformationSet;
import jdplus.toolkit.base.api.processing.ProcSpecification;
import jdplus.toolkit.base.api.timeseries.AbstractTsDocument;
import jdplus.toolkit.base.api.timeseries.TsDomain;
import jdplus.tramoseats.base.api.tramo.TramoSpec;
import jdplus.tramoseats.base.api.tramoseats.TramoSeatsSpec;
import jdplus.tramoseats.base.core.tramo.TramoDocument;
import jdplus.tramoseats.base.core.tramoseats.TramoSeatsDocument;
import jdplus.tramoseats.base.information.TramoSeatsSpecMapping;
import jdplus.tramoseats.base.information.TramoSpecMapping;
import jdplus.x13.base.api.regarima.RegArimaSpec;
import jdplus.x13.base.api.x13.X13Spec;
import jdplus.x13.base.core.x13.X13Document;
import jdplus.x13.base.core.x13.regarima.RegArimaDocument;
import jdplus.x13.base.information.RegArimaSpecMapping;
import jdplus.x13.base.information.X13SpecMapping;

/**
 * Statistical methods available through documents.
 */
@lombok.AllArgsConstructor
enum Method {
    X13("X13", X13Document::new, X13Spec.allSpecifications()) {
        @Override
        InformationSet write(ProcSpecification spec, TsDomain domain) {
            return X13SpecMapping.write((X13Spec) spec, domain, true);
        }

        @Override
        ProcSpecification read(InformationSet info, TsDomain domain) {
            return X13SpecMapping.readV3(info, domain);
        }
    },
    TRAMOSEATS("TramoSeats", TramoSeatsDocument::new, TramoSeatsSpec.allSpecifications()) {
        @Override
        InformationSet write(ProcSpecification spec, TsDomain domain) {
            return TramoSeatsSpecMapping.write((TramoSeatsSpec) spec, domain, true);
        }

        @Override
        ProcSpecification read(InformationSet info, TsDomain domain) {
            return TramoSeatsSpecMapping.readV3(info, domain);
        }
    },
    TRAMO("Tramo", TramoDocument::new, TramoSpec.allSpecifications()) {
        @Override
        InformationSet write(ProcSpecification spec, TsDomain domain) {
            return TramoSpecMapping.write((TramoSpec) spec, domain, true);
        }

        @Override
        ProcSpecification read(InformationSet info, TsDomain domain) {
            return TramoSpecMapping.readV3(info, domain);
        }
    },
    REGARIMA("RegArima", RegArimaDocument::new, RegArimaSpec.allSpecifications()) {
        @Override
        InformationSet write(ProcSpecification spec, TsDomain domain) {
            return RegArimaSpecMapping.write((RegArimaSpec) spec, domain, true);
        }

        @Override
        ProcSpecification read(InformationSet info, TsDomain domain) {
            return RegArimaSpecMapping.readV3(info, domain);
        }
    };

    final String label;
    private final Supplier<? extends AbstractTsDocument<?, ?>> factory;
    private final ProcSpecification[] specifications;

    abstract InformationSet write(ProcSpecification spec, TsDomain domain);

    abstract ProcSpecification read(InformationSet info, TsDomain domain);

    @SuppressWarnings("unchecked")
    AbstractTsDocument<ProcSpecification, ?> newDocument() {
        return (AbstractTsDocument<ProcSpecification, ?>) factory.get();
    }

    static Method of(ProcSpecification spec) {
        return Arrays.stream(values())
                .filter(method -> method.specifications[0].getClass().isInstance(spec))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Unsupported method '" + spec.getAlgorithmDescriptor().getName() + "'"));
    }

    List<String> specificationNames() {
        return Arrays.stream(specifications).map(ProcSpecification::display).toList();
    }

    ProcSpecification specification(String name) {
        return Arrays.stream(specifications)
                .filter(spec -> spec.display().equalsIgnoreCase(name))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown specification '" + name + "'"));
    }
}
