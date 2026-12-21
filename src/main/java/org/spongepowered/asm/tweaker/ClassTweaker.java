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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.tweaker.AccessConfig.ClassRules;
import org.spongepowered.asm.tweaker.AccessConfig.SideBundle;
import org.spongepowered.asm.tweaker.AccessConfig.TargetSpec;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Stateless pure-ASM bytecode tweaker for {@code access} ({@code accessible},
 * {@code extendable}, {@code mutable}) and {@code interfaces} rules defined in
 * the unified Mixin V1 configuration format. Can be invoked both at runtime
 * before Mixin application and at compile time by a Gradle plugin on JARs.
 */
public final class ClassTweaker {

    private static final int ACCESS_MASK = Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED | Opcodes.ACC_PRIVATE;

    private ClassTweaker() {
    }

    /**
     * Parse unified config JSON from a string for all sides.
     *
     * @param json JSON string
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(String json) {
        return ClassTweaker.parseConfig(json, null);
    }

    /**
     * Parse unified config JSON from a string filtered by active sides.
     *
     * @param json JSON string
     * @param activeSides active side names (or {@code null} for all sides)
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(String json, Set<String> activeSides) {
        JsonElement element = new JsonParser().parse(json);
        if (element == null || !element.isJsonObject()) {
            return AccessConfig.EMPTY;
        }
        return ClassTweaker.parseConfig(element.getAsJsonObject(), activeSides);
    }

    /**
     * Parse unified config JSON from an {@link InputStream} for all sides.
     *
     * @param stream JSON input stream
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(InputStream stream) {
        return ClassTweaker.parseConfig(stream, null);
    }

    /**
     * Parse unified config JSON from an {@link InputStream} filtered by active sides.
     *
     * @param stream JSON input stream
     * @param activeSides active side names (or {@code null} for all sides)
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(InputStream stream, Set<String> activeSides) {
        return ClassTweaker.parseConfig(new InputStreamReader(stream, StandardCharsets.UTF_8), activeSides);
    }

    /**
     * Parse unified config JSON from a {@link Reader} for all sides.
     *
     * @param reader JSON reader
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(Reader reader) {
        return ClassTweaker.parseConfig(reader, null);
    }

    /**
     * Parse unified config JSON from a {@link Reader} filtered by active sides.
     *
     * @param reader JSON reader
     * @param activeSides active side names (or {@code null} for all sides)
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(Reader reader, Set<String> activeSides) {
        JsonElement element = new JsonParser().parse(reader);
        if (element == null || !element.isJsonObject()) {
            return AccessConfig.EMPTY;
        }
        return ClassTweaker.parseConfig(element.getAsJsonObject(), activeSides);
    }

    /**
     * Parse unified config JSON from a {@link JsonObject} for all sides.
     *
     * @param root root JSON object
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(JsonObject root) {
        return ClassTweaker.parseConfig(root, null);
    }

    /**
     * Parse unified config JSON from a {@link JsonObject} filtered by active sides.
     *
     * @param root root JSON object
     * @param activeSides active side names (or {@code null} for all sides)
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseConfig(JsonObject root, Set<String> activeSides) {
        if (root == null) {
            return AccessConfig.EMPTY;
        }
        JsonElement accessEl = root.get("access");
        JsonElement interfacesEl = root.get("interfaces");
        return ClassTweaker.parseSections(
                accessEl != null && accessEl.isJsonObject() ? accessEl.getAsJsonObject() : null,
                interfacesEl != null && interfacesEl.isJsonObject() ? interfacesEl.getAsJsonObject() : null,
                activeSides);
    }

    /**
     * Parse {@code access} and {@code interfaces} JSON sections directly.
     *
     * @param accessObj {@code access} JSON object (may be {@code null})
     * @param interfacesObj {@code interfaces} JSON object (may be {@code null})
     * @param activeSides active side names (or {@code null} for all sides)
     * @return parsed {@link AccessConfig}
     */
    public static AccessConfig parseSections(JsonObject accessObj, JsonObject interfacesObj, Set<String> activeSides) {
        Map<String, SideBundle> bundles = new LinkedHashMap<String, SideBundle>();

        if (accessObj != null) {
            ClassTweaker.parseAccessObject(accessObj, bundles);
        }
        if (interfacesObj != null) {
            ClassTweaker.parseInterfacesObject(interfacesObj, bundles);
        }

        return AccessConfig.fromBundles(bundles, activeSides);
    }

    private static SideBundle getBundle(Map<String, SideBundle> bundles, String side) {
        String key = side == null ? AccessConfig.SIDE_COMMON : side.toLowerCase(Locale.ROOT);
        SideBundle bundle = bundles.get(key);
        if (bundle == null) {
            bundle = new SideBundle();
            bundles.put(key, bundle);
        }
        return bundle;
    }

    private static void parseAccessObject(JsonObject accessObj, Map<String, SideBundle> bundles) {
        for (Map.Entry<String, JsonElement> entry : accessObj.entrySet()) {
            String key = entry.getKey();
            JsonElement val = entry.getValue();
            if (val == null || val.isJsonNull()) {
                continue;
            }
            if (ClassTweaker.isAccessKind(key)) {
                if (val.isJsonArray()) {
                    ClassTweaker.addAccessSpecs(ClassTweaker.getBundle(bundles, AccessConfig.SIDE_COMMON), key, val.getAsJsonArray());
                } else if (val.isJsonObject()) {
                    for (Map.Entry<String, JsonElement> sideEntry : val.getAsJsonObject().entrySet()) {
                        if (sideEntry.getValue() != null && sideEntry.getValue().isJsonArray()) {
                            ClassTweaker.addAccessSpecs(
                                    ClassTweaker.getBundle(bundles, sideEntry.getKey()),
                                    key,
                                    sideEntry.getValue().getAsJsonArray());
                        }
                    }
                }
            } else if (val.isJsonObject()) {
                SideBundle sideBundle = ClassTweaker.getBundle(bundles, key);
                JsonObject sideObj = val.getAsJsonObject();
                for (Map.Entry<String, JsonElement> kindEntry : sideObj.entrySet()) {
                    String kind = kindEntry.getKey();
                    JsonElement arr = kindEntry.getValue();
                    if (ClassTweaker.isAccessKind(kind) && arr != null && arr.isJsonArray()) {
                        ClassTweaker.addAccessSpecs(sideBundle, kind, arr.getAsJsonArray());
                    }
                }
            }
        }
    }

    private static boolean isAccessKind(String key) {
        return "accessible".equals(key) || "extendable".equals(key) || "mutable".equals(key);
    }

    private static void addAccessSpecs(SideBundle bundle, String kind, JsonArray array) {
        Set<TargetSpec> target;
        if ("accessible".equals(kind)) {
            target = bundle.accessible;
        } else if ("extendable".equals(kind)) {
            target = bundle.extendable;
        } else if ("mutable".equals(kind)) {
            target = bundle.mutable;
        } else {
            return;
        }
        for (JsonElement item : array) {
            if (item != null && item.isJsonPrimitive()) {
                target.add(TargetSpec.parse(item.getAsString()));
            }
        }
    }

    private static void parseInterfacesObject(JsonObject interfacesObj, Map<String, SideBundle> bundles) {
        for (Map.Entry<String, JsonElement> entry : interfacesObj.entrySet()) {
            String key = entry.getKey();
            JsonElement val = entry.getValue();
            if (val == null || val.isJsonNull()) {
                continue;
            }
            if (val.isJsonArray()) {
                SideBundle common = ClassTweaker.getBundle(bundles, AccessConfig.SIDE_COMMON);
                String targetInternal = AccessConfig.toInternalName(key);
                for (JsonElement ifaceEl : val.getAsJsonArray()) {
                    if (ifaceEl != null && ifaceEl.isJsonPrimitive()) {
                        common.addInterface(targetInternal, AccessConfig.toInternalName(ifaceEl.getAsString()));
                    }
                }
            } else if (val.isJsonObject()) {
                SideBundle sideBundle = ClassTweaker.getBundle(bundles, key);
                for (Map.Entry<String, JsonElement> targetEntry : val.getAsJsonObject().entrySet()) {
                    if (targetEntry.getValue() != null && targetEntry.getValue().isJsonArray()) {
                        String targetInternal = AccessConfig.toInternalName(targetEntry.getKey());
                        for (JsonElement ifaceEl : targetEntry.getValue().getAsJsonArray()) {
                            if (ifaceEl != null && ifaceEl.isJsonPrimitive()) {
                                sideBundle.addInterface(targetInternal, AccessConfig.toInternalName(ifaceEl.getAsString()));
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Transform raw class bytes according to {@code config}.
     * Returns the original {@code classBytes} array unchanged if no rules apply.
     *
     * @param classBytes raw class bytecode
     * @param config access and interface rules
     * @return transformed bytecode, or {@code classBytes} if unmodified
     */
    public static byte[] transformClass(byte[] classBytes, AccessConfig config) {
        if (classBytes == null || config == null || config.isEmpty()) {
            return classBytes;
        }
        ClassReader reader = new ClassReader(classBytes);
        String internalName = reader.getClassName();
        if (!config.targetsClass(internalName)) {
            return classBytes;
        }
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        if (!ClassTweaker.transformClassNode(node, config)) {
            return classBytes;
        }
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    /**
     * Apply {@code config} transformations directly to an ASM {@link ClassNode}.
     *
     * @param node target class node
     * @param config access and interface rules
     * @return {@code true} if the class node was modified
     */
    public static boolean transformClassNode(ClassNode node, AccessConfig config) {
        if (node == null || config == null || config.isEmpty()) {
            return false;
        }
        ClassRules rules = config.getRulesForClass(node.name);
        if (rules == null) {
            return false;
        }

        boolean modified = false;

        // 1. Class-level accessible
        if (rules.isClassAccessible()) {
            int updated = ClassTweaker.makePublic(node.access);
            if (updated != node.access) {
                node.access = updated;
                modified = true;
            }
            modified |= ClassTweaker.updateInnerClassAccess(node, true, false);
        }

        // 2. Class-level extendable
        if (rules.isClassExtendable()) {
            int updated = node.access & ~Opcodes.ACC_FINAL;
            if ((updated & ClassTweaker.ACCESS_MASK) == 0) {
                updated = ClassTweaker.makePublic(updated);
            }
            if (updated != node.access) {
                node.access = updated;
                modified = true;
            }
            modified |= ClassTweaker.updateInnerClassAccess(node, false, true);
        }

        // Track widened private non-constructor, non-static methods for INVOKESPECIAL -> INVOKEVIRTUAL rewrite
        Set<String> widenedPrivateMethods = new HashSet<String>();

        // 3. Field rules: accessible, mutable
        if (node.fields != null) {
            for (FieldNode field : node.fields) {
                if (ClassTweaker.matchesMember(rules.getAccessibleMembers(), field.name, field.desc)) {
                    int updated = ClassTweaker.makePublic(field.access);
                    if (updated != field.access) {
                        field.access = updated;
                        modified = true;
                    }
                }
                if (ClassTweaker.matchesMember(rules.getMutableMembers(), field.name, field.desc)) {
                    int updated = field.access & ~Opcodes.ACC_FINAL;
                    if (updated != field.access) {
                        field.access = updated;
                        modified = true;
                    }
                }
            }
        }

        // 4. Method rules: accessible, extendable
        if (node.methods != null) {
            for (MethodNode method : node.methods) {
                boolean wasPrivate = (method.access & Opcodes.ACC_PRIVATE) != 0;
                boolean isNonCtorInstance = !"<init>".equals(method.name)
                        && !"<clinit>".equals(method.name)
                        && (method.access & Opcodes.ACC_STATIC) == 0;
                boolean methodWidenedFromPrivate = false;

                if (ClassTweaker.matchesMember(rules.getAccessibleMembers(), method.name, method.desc)) {
                    int updated = ClassTweaker.makePublic(method.access);
                    if (updated != method.access) {
                        method.access = updated;
                        modified = true;
                        if (wasPrivate && isNonCtorInstance) {
                            methodWidenedFromPrivate = true;
                        }
                    }
                }

                if (ClassTweaker.matchesMember(rules.getExtendableMembers(), method.name, method.desc)) {
                    int updated = method.access & ~Opcodes.ACC_FINAL;
                    if ((updated & Opcodes.ACC_PRIVATE) != 0) {
                        updated = (updated & ~ClassTweaker.ACCESS_MASK) | Opcodes.ACC_PROTECTED;
                        if (isNonCtorInstance) {
                            methodWidenedFromPrivate = true;
                        }
                    }
                    if (updated != method.access) {
                        method.access = updated;
                        modified = true;
                    }
                }

                if (methodWidenedFromPrivate) {
                    widenedPrivateMethods.add(method.name + method.desc);
                }
            }
        }

        // 5. Rewrite INVOKESPECIAL -> INVOKEVIRTUAL for widened private non-constructor instance methods
        if (!widenedPrivateMethods.isEmpty() && node.methods != null) {
            for (MethodNode method : node.methods) {
                if (method.instructions == null) {
                    continue;
                }
                for (AbstractInsnNode insn = method.instructions.getFirst(); insn != null; insn = insn.getNext()) {
                    if (insn.getOpcode() == Opcodes.INVOKESPECIAL && insn instanceof MethodInsnNode) {
                        MethodInsnNode call = (MethodInsnNode)insn;
                        if (node.name.equals(call.owner) && widenedPrivateMethods.contains(call.name + call.desc)) {
                            call.setOpcode(Opcodes.INVOKEVIRTUAL);
                            modified = true;
                        }
                    }
                }
            }
        }

        // 6. Interface injections
        if (!rules.getInterfaces().isEmpty()) {
            for (String iface : rules.getInterfaces()) {
                if (!node.interfaces.contains(iface)) {
                    node.interfaces.add(iface);
                    modified = true;
                }
            }
        }

        return modified;
    }

    private static int makePublic(int access) {
        return (access & ~ClassTweaker.ACCESS_MASK) | Opcodes.ACC_PUBLIC;
    }

    private static boolean updateInnerClassAccess(ClassNode node, boolean makePublic, boolean makeExtendable) {
        if (node.innerClasses == null) {
            return false;
        }
        boolean modified = false;
        for (InnerClassNode inner : node.innerClasses) {
            if (!node.name.equals(inner.name)) {
                continue;
            }
            int updated = inner.access;
            if (makePublic) {
                updated = ClassTweaker.makePublic(updated);
            }
            if (makeExtendable) {
                updated &= ~Opcodes.ACC_FINAL;
                if ((updated & ClassTweaker.ACCESS_MASK) == 0) {
                    updated = ClassTweaker.makePublic(updated);
                }
            }
            if (updated != inner.access) {
                inner.access = updated;
                modified = true;
            }
        }
        return modified;
    }

    private static boolean matchesMember(Set<TargetSpec> specs, String name, String desc) {
        if (specs.isEmpty()) {
            return false;
        }
        for (TargetSpec spec : specs) {
            if (!name.equals(spec.getMemberName())) {
                continue;
            }
            if (spec.getMemberDesc() == null || spec.getMemberDesc().equals(desc)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Transform all matching {@code .class} entries in {@code inputJar} and write the result
     * to {@code outputJar}. Non-matching entries are copied verbatim.
     *
     * @param inputJar source JAR path
     * @param outputJar destination JAR path
     * @param config access and interface rules
     * @throws IOException on I/O error
     */
    public static void applyToJar(Path inputJar, Path outputJar, AccessConfig config) throws IOException {
        Path parent = outputJar.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(inputJar));
                ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outputJar))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String entryName = entry.getName();
                ZipEntry outEntry = new ZipEntry(entryName);
                outEntry.setTime(entry.getTime());
                zos.putNextEntry(outEntry);

                if (!entry.isDirectory()) {
                    byte[] data = ClassTweaker.readAllBytes(zis);
                    if (entryName.endsWith(".class") && config != null && !config.isEmpty()) {
                        data = ClassTweaker.transformClass(data, config);
                    }
                    zos.write(data);
                }

                zos.closeEntry();
                zis.closeEntry();
            }
        }
    }

    private static byte[] readAllBytes(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            baos.write(buffer, 0, read);
        }
        return baos.toByteArray();
    }

}
