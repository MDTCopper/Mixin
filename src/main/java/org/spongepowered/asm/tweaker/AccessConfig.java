/*
 * This file is part of Mixin, licensed under the MIT License (MIT).
 *
 * Copyright (c) SpongePowered <https://www.spongepowered.org>
 * Copyright (c) contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package org.spongepowered.asm.tweaker;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Parsed access-widening and interface-injection rules for {@link ClassTweaker}.
 * Pure Java / ZERO Guava.
 */
public final class AccessConfig {

    /**
     * Default side tag that is always active regardless of environment.
     */
    public static final String SIDE_COMMON = "common";

    /**
     * Empty configuration instance.
     */
    public static final AccessConfig EMPTY = new AccessConfig(
            Collections.<String, ClassRules>emptyMap(),
            Collections.<String, SideBundle>emptyMap());

    /**
     * Parsed target specification ({@code pkg.Class}, {@code pkg.Class#field},
     * {@code pkg.Class#method}, or {@code pkg.Class#method(desc)}).
     */
    public static final class TargetSpec {

        private final String raw;
        private final String owner;
        private final String memberName;
        private final String memberDesc;

        private TargetSpec(String raw, String owner, String memberName, String memberDesc) {
            this.raw = raw;
            this.owner = owner;
            this.memberName = memberName;
            this.memberDesc = memberDesc;
        }

        /**
         * Parse a target spec string.
         *
         * @param spec target spec string
         * @return parsed {@link TargetSpec}
         * @throws IllegalArgumentException if {@code spec} is null, blank, or malformed
         */
        public static TargetSpec parse(String spec) {
            if (spec == null) {
                throw new IllegalArgumentException("Target spec must not be null");
            }
            String trimmed = spec.trim();
            if (trimmed.isEmpty()) {
                throw new IllegalArgumentException("Target spec must not be empty");
            }

            int hashIdx = trimmed.indexOf('#');
            if (hashIdx < 0) {
                String owner = AccessConfig.toInternalName(trimmed);
                if (owner.isEmpty()) {
                    throw new IllegalArgumentException("Invalid class target spec: " + spec);
                }
                return new TargetSpec(trimmed, owner, null, null);
            }

            String ownerPart = trimmed.substring(0, hashIdx).trim();
            String memberPart = trimmed.substring(hashIdx + 1).trim();
            if (ownerPart.isEmpty() || memberPart.isEmpty()) {
                throw new IllegalArgumentException("Invalid member target spec: " + spec);
            }

            String owner = AccessConfig.toInternalName(ownerPart);
            int parenIdx = memberPart.indexOf('(');
            if (parenIdx < 0) {
                return new TargetSpec(trimmed, owner, memberPart, null);
            }

            String name = memberPart.substring(0, parenIdx).trim();
            String desc = memberPart.substring(parenIdx).trim().replace('.', '/');
            if (name.isEmpty() || !desc.contains(")")) {
                throw new IllegalArgumentException("Invalid method descriptor target spec: " + spec);
            }
            return new TargetSpec(trimmed, owner, name, desc);
        }

        /**
         * Get the original spec string.
         *
         * @return raw spec
         */
        public String getRaw() {
            return this.raw;
        }

        /**
         * Get the internal owner class name (slash-separated).
         *
         * @return internal class name
         */
        public String getOwner() {
            return this.owner;
        }

        /**
         * Get the member name, or {@code null} if this targets a class.
         *
         * @return member name or {@code null}
         */
        public String getMemberName() {
            return this.memberName;
        }

        /**
         * Get the method descriptor (slash-separated), or {@code null} if unspecified.
         *
         * @return descriptor or {@code null}
         */
        public String getMemberDesc() {
            return this.memberDesc;
        }

        /**
         * Check whether this spec targets a class rather than a member.
         *
         * @return {@code true} if class-level target
         */
        public boolean isClassTarget() {
            return this.memberName == null;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof TargetSpec)) {
                return false;
            }
            TargetSpec other = (TargetSpec)obj;
            return Objects.equals(this.owner, other.owner)
                    && Objects.equals(this.memberName, other.memberName)
                    && Objects.equals(this.memberDesc, other.memberDesc);
        }

        @Override
        public int hashCode() {
            return Objects.hash(this.owner, this.memberName, this.memberDesc);
        }

        @Override
        public String toString() {
            return this.raw;
        }

    }

    /**
     * Aggregated rules targeting a single class (keyed by internal name).
     */
    public static final class ClassRules {

        private final boolean classAccessible;
        private final boolean classExtendable;
        private final Set<TargetSpec> accessibleMembers;
        private final Set<TargetSpec> extendableMembers;
        private final Set<TargetSpec> mutableMembers;
        private final List<String> interfaces;

        ClassRules(boolean classAccessible, boolean classExtendable,
                Set<TargetSpec> accessibleMembers, Set<TargetSpec> extendableMembers,
                Set<TargetSpec> mutableMembers, List<String> interfaces) {
            this.classAccessible = classAccessible;
            this.classExtendable = classExtendable;
            this.accessibleMembers = Collections.unmodifiableSet(accessibleMembers);
            this.extendableMembers = Collections.unmodifiableSet(extendableMembers);
            this.mutableMembers = Collections.unmodifiableSet(mutableMembers);
            this.interfaces = Collections.unmodifiableList(interfaces);
        }

        /**
         * Check if the class itself should be widened to public.
         *
         * @return {@code true} if class is marked accessible
         */
        public boolean isClassAccessible() {
            return this.classAccessible;
        }

        /**
         * Check if the class itself should be made non-final and extendable.
         *
         * @return {@code true} if class is marked extendable
         */
        public boolean isClassExtendable() {
            return this.classExtendable;
        }

        /**
         * Get member-level accessible specs for this class.
         *
         * @return immutable set of member specs
         */
        public Set<TargetSpec> getAccessibleMembers() {
            return this.accessibleMembers;
        }

        /**
         * Get member-level extendable specs for this class.
         *
         * @return immutable set of member specs
         */
        public Set<TargetSpec> getExtendableMembers() {
            return this.extendableMembers;
        }

        /**
         * Get member-level mutable specs for this class.
         *
         * @return immutable set of member specs
         */
        public Set<TargetSpec> getMutableMembers() {
            return this.mutableMembers;
        }

        /**
         * Get internal names of interfaces to inject on this class.
         *
         * @return immutable list of internal interface names
         */
        public List<String> getInterfaces() {
            return this.interfaces;
        }

    }

    /**
     * Mutable rules bundle for a single side.
     */
    static final class SideBundle {

        final Set<TargetSpec> accessible = new LinkedHashSet<TargetSpec>();
        final Set<TargetSpec> extendable = new LinkedHashSet<TargetSpec>();
        final Set<TargetSpec> mutable = new LinkedHashSet<TargetSpec>();
        final Map<String, List<String>> interfaces = new LinkedHashMap<String, List<String>>();

        boolean isEmpty() {
            return this.accessible.isEmpty() && this.extendable.isEmpty()
                    && this.mutable.isEmpty() && this.interfaces.isEmpty();
        }

        void addInterface(String targetInternalName, String interfaceInternalName) {
            List<String> list = this.interfaces.get(targetInternalName);
            if (list == null) {
                list = new ArrayList<String>();
                this.interfaces.put(targetInternalName, list);
            }
            if (!list.contains(interfaceInternalName)) {
                list.add(interfaceInternalName);
            }
        }

        void mergeFrom(SideBundle other) {
            this.accessible.addAll(other.accessible);
            this.extendable.addAll(other.extendable);
            this.mutable.addAll(other.mutable);
            for (Map.Entry<String, List<String>> entry : other.interfaces.entrySet()) {
                for (String iface : entry.getValue()) {
                    this.addInterface(entry.getKey(), iface);
                }
            }
        }

    }

    /**
     * Mutable accumulator for building {@link AccessConfig} instances.
     */
    static final class MutableClassRules {

        boolean classAccessible;
        boolean classExtendable;
        final Set<TargetSpec> accessibleMembers = new LinkedHashSet<TargetSpec>();
        final Set<TargetSpec> extendableMembers = new LinkedHashSet<TargetSpec>();
        final Set<TargetSpec> mutableMembers = new LinkedHashSet<TargetSpec>();
        final List<String> interfaces = new ArrayList<String>();

        ClassRules build() {
            return new ClassRules(
                    this.classAccessible,
                    this.classExtendable,
                    new LinkedHashSet<TargetSpec>(this.accessibleMembers),
                    new LinkedHashSet<TargetSpec>(this.extendableMembers),
                    new LinkedHashSet<TargetSpec>(this.mutableMembers),
                    new ArrayList<String>(this.interfaces));
        }

    }

    private final Map<String, ClassRules> rulesByClass;
    private final Map<String, SideBundle> rulesBySide;

    private AccessConfig(Map<String, ClassRules> rulesByClass, Map<String, SideBundle> rulesBySide) {
        this.rulesByClass = Collections.unmodifiableMap(rulesByClass);
        this.rulesBySide = rulesBySide;
    }

    static AccessConfig fromBundles(Map<String, SideBundle> bundles, Set<String> activeSides) {
        if (bundles == null || bundles.isEmpty()) {
            return AccessConfig.EMPTY;
        }

        Map<String, MutableClassRules> byClass = new LinkedHashMap<String, MutableClassRules>();
        for (Map.Entry<String, SideBundle> entry : bundles.entrySet()) {
            String side = entry.getKey();
            if (!AccessConfig.isSideActive(side, activeSides)) {
                continue;
            }
            SideBundle bundle = entry.getValue();
            for (TargetSpec spec : bundle.accessible) {
                MutableClassRules target = AccessConfig.getOrCreate(byClass, spec.getOwner());
                if (spec.isClassTarget()) {
                    target.classAccessible = true;
                } else {
                    target.accessibleMembers.add(spec);
                }
            }
            for (TargetSpec spec : bundle.extendable) {
                MutableClassRules target = AccessConfig.getOrCreate(byClass, spec.getOwner());
                if (spec.isClassTarget()) {
                    target.classExtendable = true;
                } else {
                    target.extendableMembers.add(spec);
                }
            }
            for (TargetSpec spec : bundle.mutable) {
                MutableClassRules target = AccessConfig.getOrCreate(byClass, spec.getOwner());
                if (!spec.isClassTarget()) {
                    target.mutableMembers.add(spec);
                }
            }
            for (Map.Entry<String, List<String>> ifaceEntry : bundle.interfaces.entrySet()) {
                MutableClassRules target = AccessConfig.getOrCreate(byClass, ifaceEntry.getKey());
                for (String iface : ifaceEntry.getValue()) {
                    if (!target.interfaces.contains(iface)) {
                        target.interfaces.add(iface);
                    }
                }
            }
        }

        if (byClass.isEmpty()) {
            return new AccessConfig(Collections.<String, ClassRules>emptyMap(), bundles);
        }

        Map<String, ClassRules> built = new LinkedHashMap<String, ClassRules>();
        for (Map.Entry<String, MutableClassRules> entry : byClass.entrySet()) {
            built.put(entry.getKey(), entry.getValue().build());
        }
        return new AccessConfig(built, bundles);
    }

    private static MutableClassRules getOrCreate(Map<String, MutableClassRules> map, String owner) {
        MutableClassRules rules = map.get(owner);
        if (rules == null) {
            rules = new MutableClassRules();
            map.put(owner, rules);
        }
        return rules;
    }

    /**
     * Check whether a side tag is active for the given active side set.
     * {@code "common"} is always active; a {@code null} {@code activeSides} means all sides active.
     *
     * @param side side name to test
     * @param activeSides active sides (or {@code null} for all)
     * @return {@code true} if active
     */
    public static boolean isSideActive(String side, Set<String> activeSides) {
        if (side == null || AccessConfig.SIDE_COMMON.equalsIgnoreCase(side)) {
            return true;
        }
        if (activeSides == null) {
            return true;
        }
        String lower = side.toLowerCase(Locale.ROOT);
        for (String active : activeSides) {
            if (active != null && lower.equals(active.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Convert a dotted or slash-separated class name to internal (slash-separated) format.
     *
     * @param className class name
     * @return internal class name
     */
    public static String toInternalName(String className) {
        return className.trim().replace('.', '/');
    }

    /**
     * Return a new {@link AccessConfig} filtered to the given active sides (plus {@code "common"}).
     *
     * @param activeSides active side names (or {@code null} for all sides)
     * @return filtered {@link AccessConfig}
     */
    public AccessConfig forSides(Set<String> activeSides) {
        return AccessConfig.fromBundles(this.rulesBySide, activeSides);
    }

    /**
     * Check whether this config contains no active rules.
     *
     * @return {@code true} if empty
     */
    public boolean isEmpty() {
        return this.rulesByClass.isEmpty();
    }

    /**
     * Check whether any active rule targets the given internal class name.
     *
     * @param internalName slash-separated internal class name
     * @return {@code true} if targeted
     */
    public boolean targetsClass(String internalName) {
        return this.rulesByClass.containsKey(internalName);
    }

    /**
     * Get the active rules for a specific internal class name.
     *
     * @param internalName slash-separated internal class name
     * @return {@link ClassRules}, or {@code null} if untargeted
     */
    public ClassRules getRulesForClass(String internalName) {
        return this.rulesByClass.get(internalName);
    }

    /**
     * Get all targeted internal class names.
     *
     * @return immutable set of internal class names
     */
    public Set<String> getTargetClasses() {
        return this.rulesByClass.keySet();
    }

    /**
     * Get the map of rules keyed by internal class name.
     *
     * @return immutable map
     */
    public Map<String, ClassRules> getRulesByClass() {
        return this.rulesByClass;
    }

    /**
     * Get all active accessible target specs.
     *
     * @return immutable list of accessible specs
     */
    public List<TargetSpec> getAccessibleSpecs() {
        List<TargetSpec> list = new ArrayList<TargetSpec>();
        for (Map.Entry<String, ClassRules> entry : this.rulesByClass.entrySet()) {
            if (entry.getValue().isClassAccessible()) {
                list.add(new TargetSpec(entry.getKey().replace('/', '.'), entry.getKey(), null, null));
            }
            list.addAll(entry.getValue().getAccessibleMembers());
        }
        return Collections.unmodifiableList(list);
    }

    /**
     * Get all active extendable target specs.
     *
     * @return immutable list of extendable specs
     */
    public List<TargetSpec> getExtendableSpecs() {
        List<TargetSpec> list = new ArrayList<TargetSpec>();
        for (Map.Entry<String, ClassRules> entry : this.rulesByClass.entrySet()) {
            if (entry.getValue().isClassExtendable()) {
                list.add(new TargetSpec(entry.getKey().replace('/', '.'), entry.getKey(), null, null));
            }
            list.addAll(entry.getValue().getExtendableMembers());
        }
        return Collections.unmodifiableList(list);
    }

    /**
     * Get all active mutable target specs.
     *
     * @return immutable list of mutable specs
     */
    public List<TargetSpec> getMutableSpecs() {
        List<TargetSpec> list = new ArrayList<TargetSpec>();
        for (ClassRules rules : this.rulesByClass.values()) {
            list.addAll(rules.getMutableMembers());
        }
        return Collections.unmodifiableList(list);
    }

    /**
     * Get all active interface injections keyed by internal target class name.
     *
     * @return immutable map of target internal name to list of internal interface names
     */
    public Map<String, List<String>> getInterfacesMap() {
        Map<String, List<String>> map = new LinkedHashMap<String, List<String>>();
        for (Map.Entry<String, ClassRules> entry : this.rulesByClass.entrySet()) {
            if (!entry.getValue().getInterfaces().isEmpty()) {
                map.put(entry.getKey(), entry.getValue().getInterfaces());
            }
        }
        return Collections.unmodifiableMap(map);
    }

    /**
     * Create an {@link AccessConfig} containing programmatic interface injections
     * on the {@link #SIDE_COMMON} side (e.g. from a compile-time Gradle plugin).
     * Both dotted and slash-separated class/interface names are accepted.
     *
     * @param interfaces map of target class name to interface names to inject
     * @return new {@link AccessConfig}, or {@link #EMPTY} if {@code interfaces} is null/empty
     */
    public static AccessConfig withInterfaces(Map<String, List<String>> interfaces) {
        if (interfaces == null || interfaces.isEmpty()) {
            return AccessConfig.EMPTY;
        }
        SideBundle common = new SideBundle();
        for (Map.Entry<String, List<String>> entry : interfaces.entrySet()) {
            String target = entry.getKey();
            List<String> ifaces = entry.getValue();
            if (target == null || target.trim().isEmpty() || ifaces == null || ifaces.isEmpty()) {
                continue;
            }
            String targetInternal = AccessConfig.toInternalName(target);
            for (String iface : ifaces) {
                if (iface != null && !iface.trim().isEmpty()) {
                    common.addInterface(targetInternal, AccessConfig.toInternalName(iface));
                }
            }
        }
        if (common.isEmpty()) {
            return AccessConfig.EMPTY;
        }
        Map<String, SideBundle> bundles = new LinkedHashMap<String, SideBundle>();
        bundles.put(AccessConfig.SIDE_COMMON, common);
        return AccessConfig.fromBundles(bundles, null);
    }

    /**
     * Return a new {@link AccessConfig} combining this config's rules with the
     * given programmatic interface injections on {@link #SIDE_COMMON}.
     *
     * @param interfaces map of target class name to interface names to inject
     * @return combined {@link AccessConfig}
     */
    public AccessConfig withAddedInterfaces(Map<String, List<String>> interfaces) {
        return this.merge(AccessConfig.withInterfaces(interfaces));
    }

    /**
     * Merge this {@link AccessConfig} with another, combining all side bundles.
     *
     * @param other config to merge (may be {@code null} or empty)
     * @return merged {@link AccessConfig}
     */
    public AccessConfig merge(AccessConfig other) {
        if (other == null || (other.rulesBySide.isEmpty() && other.isEmpty())) {
            return this;
        }
        if (this.rulesBySide.isEmpty() && this.isEmpty()) {
            return other;
        }
        Map<String, SideBundle> merged = new LinkedHashMap<String, SideBundle>();
        for (Map.Entry<String, SideBundle> entry : this.rulesBySide.entrySet()) {
            SideBundle copy = new SideBundle();
            copy.mergeFrom(entry.getValue());
            merged.put(entry.getKey(), copy);
        }
        for (Map.Entry<String, SideBundle> entry : other.rulesBySide.entrySet()) {
            SideBundle target = merged.get(entry.getKey());
            if (target == null) {
                target = new SideBundle();
                merged.put(entry.getKey(), target);
            }
            target.mergeFrom(entry.getValue());
        }
        return AccessConfig.fromBundles(merged, null);
    }

}
