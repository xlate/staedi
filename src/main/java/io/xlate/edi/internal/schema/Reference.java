/*******************************************************************************
 * Copyright 2017 xlate.io LLC, http://www.xlate.io
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 ******************************************************************************/
package io.xlate.edi.internal.schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import io.xlate.edi.schema.EDIReference;
import io.xlate.edi.schema.EDIType;

public class Reference implements EDIReference {

    private static final String TOSTRING_FORMAT = "refId: %s, minOccurs: %d, maxOccurs: %d, type: { %s }";

    private String refId;
    private EDIType.Type refTag;
    private EDIType referencedType;

    final int minOccurs;
    final int maxOccurs;
    final List<Version> versions;

    private final String title;
    private final String description;

    // Built once per instance so versioned lookups do not allocate a method reference per call
    private final Supplier<Integer> minOccursDefault = this::getMinOccurs;
    private final Supplier<Integer> maxOccursDefault = this::getMaxOccurs;

    public static class Version extends VersionedProperty {
        final Optional<Integer> minOccurs;
        final Optional<Integer> maxOccurs;

        public Version(String minVersion, String maxVersion, Integer minOccurs, Integer maxOccurs) {
            super(minVersion, maxVersion);
            this.minOccurs = Optional.ofNullable(minOccurs);
            this.maxOccurs = Optional.ofNullable(maxOccurs);
        }

        public int getMinOccurs(Reference defaultElement) {
            return minOccurs.orElseGet(defaultElement::getMinOccurs);
        }

        public int getMaxOccurs(Reference defaultElement) {
            return maxOccurs.orElseGet(defaultElement::getMaxOccurs);
        }
    }

    public Reference(String refId, EDIType.Type refTag, int minOccurs, int maxOccurs, List<Version> versions, String title, String description) {
        this.refId = refId;
        this.refTag = refTag;
        this.minOccurs = minOccurs;
        this.maxOccurs = maxOccurs;
        this.versions = Collections.unmodifiableList(new ArrayList<>(versions));
        this.title = title;
        this.description = description;
    }

    public Reference(String refId, EDIType.Type refTag, int minOccurs, int maxOccurs, String title, String description) {
        this(refId, refTag, minOccurs, maxOccurs, Collections.emptyList(), title, description);
    }

    public Reference(EDIType referencedType, int minOccurs, int maxOccurs) {
        this.referencedType = referencedType;
        this.minOccurs = minOccurs;
        this.maxOccurs = maxOccurs;
        this.versions = Collections.emptyList();
        this.title = null;
        this.description = null;
    }

    <T> T getVersionAttribute(String version, BiFunction<Version, Reference, T> versionedSupplier, Supplier<T> defaultSupplier) {
        // Indexed loop: the for-each form allocates an iterator on every call
        for (int i = 0, n = versions.size(); i < n; i++) {
            Version ver = versions.get(i);
            if (ver.appliesTo(version)) {
                return versionedSupplier.apply(ver, this);
            }
        }

        return defaultSupplier.get();
    }

    @Override
    public String toString() {
        return String.format(TOSTRING_FORMAT, refId, minOccurs, maxOccurs, referencedType);
    }

    public String getRefId() {
        return refId;
    }

    public EDIType.Type getRefTag() {
        return refTag;
    }

    @Override
    public EDIType getReferencedType() {
        return referencedType;
    }

    public void setReferencedType(EDIType referencedType) {
        this.referencedType = referencedType;
    }

    @Override
    public int getMinOccurs() {
        return minOccurs;
    }

    @Override
    public int getMaxOccurs() {
        return maxOccurs;
    }

    @Override
    public boolean hasVersions() {
        return !versions.isEmpty();
    }

    @Override
    public int getMinOccurs(String version) {
        return getVersionAttribute(version, Version::getMinOccurs, minOccursDefault);
    }

    @Override
    public int getMaxOccurs(String version) {
        return getVersionAttribute(version, Version::getMaxOccurs, maxOccursDefault);
    }

    @Override
    public String getTitle() {
        return title;
    }

    @Override
    public String getDescription() {
        return description;
    }
}
