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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

/**
 * Unit tests for {@link ClassTweaker} and {@link AccessConfig}.
 */
public class ClassTweakerTest {

    private static byte[] buildSampleClass() {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V1_8, Opcodes.ACC_FINAL, "com/example/Target", null, "java/lang/Object", new String[] { "com/example/Existing" });
        cw.visitInnerClass("com/example/Target", "com/example/Outer", "Target", Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL);

        cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "secret", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, "constant", "Ljava/lang/String;", null, null).visitEnd();

        // Constructor
        MethodVisitor init = cw.visitMethod(Opcodes.ACC_PRIVATE, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        // Private instance method
        MethodVisitor helper = cw.visitMethod(Opcodes.ACC_PRIVATE, "helper", "(I)I", null, null);
        helper.visitCode();
        helper.visitVarInsn(Opcodes.ILOAD, 1);
        helper.visitInsn(Opcodes.IRETURN);
        helper.visitMaxs(1, 2);
        helper.visitEnd();

        // Private final instance method
        MethodVisitor finalMethod = cw.visitMethod(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "locked", "()V", null, null);
        finalMethod.visitCode();
        finalMethod.visitInsn(Opcodes.RETURN);
        finalMethod.visitMaxs(0, 1);
        finalMethod.visitEnd();

        // Caller invoking constructor, super.hashCode(), helper(), and locked()
        MethodVisitor caller = cw.visitMethod(Opcodes.ACC_PUBLIC, "callAll", "()I", null, null);
        caller.visitCode();
        caller.visitTypeInsn(Opcodes.NEW, "com/example/Target");
        caller.visitInsn(Opcodes.DUP);
        caller.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/example/Target", "<init>", "()V", false);
        caller.visitInsn(Opcodes.POP);
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "hashCode", "()I", false);
        caller.visitInsn(Opcodes.POP);
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/example/Target", "locked", "()V", false);
        caller.visitVarInsn(Opcodes.ALOAD, 0);
        caller.visitInsn(Opcodes.ICONST_5);
        caller.visitMethodInsn(Opcodes.INVOKESPECIAL, "com/example/Target", "helper", "(I)I", false);
        caller.visitInsn(Opcodes.IRETURN);
        caller.visitMaxs(3, 1);
        caller.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static ClassNode readClass(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    private static FieldNode findField(ClassNode node, String name) {
        for (FieldNode f : node.fields) {
            if (name.equals(f.name)) {
                return f;
            }
        }
        return null;
    }

    private static MethodNode findMethod(ClassNode node, String name, String desc) {
        for (MethodNode m : node.methods) {
            if (name.equals(m.name) && desc.equals(m.desc)) {
                return m;
            }
        }
        return null;
    }

    @Test
    public void testTargetSpecParsing() {
        AccessConfig.TargetSpec cls = AccessConfig.TargetSpec.parse("com.example.Outer$Inner");
        assertTrue(cls.isClassTarget());
        assertEquals("com/example/Outer$Inner", cls.getOwner());

        AccessConfig.TargetSpec field = AccessConfig.TargetSpec.parse("com.example.Target#secret");
        assertFalse(field.isClassTarget());
        assertEquals("com/example/Target", field.getOwner());
        assertEquals("secret", field.getMemberName());
        assertEquals(null, field.getMemberDesc());

        AccessConfig.TargetSpec method = AccessConfig.TargetSpec.parse("com.example.Target#helper(Lcom.example.Arg;)I");
        assertFalse(method.isClassTarget());
        assertEquals("com/example/Target", method.getOwner());
        assertEquals("helper", method.getMemberName());
        assertEquals("(Lcom/example/Arg;)I", method.getMemberDesc());
    }

    @Test
    public void testAccessibleExtendableMutableAndInterfaces() {
        String json = "{\n"
                + "  \"package\": \"com.example.mixin\",\n"
                + "  \"access\": {\n"
                + "    \"accessible\": [\n"
                + "      \"com.example.Target\",\n"
                + "      \"com.example.Target#secret\",\n"
                + "      \"com.example.Target#helper(I)I\"\n"
                + "    ],\n"
                + "    \"extendable\": [\n"
                + "      \"com.example.Target\",\n"
                + "      \"com.example.Target#locked\"\n"
                + "    ],\n"
                + "    \"mutable\": [\n"
                + "      \"com.example.Target#secret\",\n"
                + "      \"com.example.Target#constant\"\n"
                + "    ]\n"
                + "  },\n"
                + "  \"interfaces\": {\n"
                + "    \"com.example.Target\": [\"com.example.Existing\", \"com.example.Injected\"]\n"
                + "  }\n"
                + "}";

        AccessConfig config = ClassTweaker.parseConfig(json);
        byte[] transformed = ClassTweaker.transformClass(ClassTweakerTest.buildSampleClass(), config);
        ClassNode node = ClassTweakerTest.readClass(transformed);

        // Class widened to public and non-final
        assertTrue((node.access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((node.access & Opcodes.ACC_FINAL) == 0);
        assertTrue((node.access & Opcodes.ACC_PRIVATE) == 0);

        // InnerClassNode updated too
        InnerClassNode inner = node.innerClasses.get(0);
        assertTrue((inner.access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((inner.access & Opcodes.ACC_FINAL) == 0);

        // Fields
        FieldNode secret = ClassTweakerTest.findField(node, "secret");
        assertNotNull(secret);
        assertTrue((secret.access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((secret.access & Opcodes.ACC_FINAL) == 0);

        FieldNode constant = ClassTweakerTest.findField(node, "constant");
        assertNotNull(constant);
        assertTrue((constant.access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((constant.access & Opcodes.ACC_FINAL) == 0);

        // Methods
        MethodNode helper = ClassTweakerTest.findMethod(node, "helper", "(I)I");
        assertNotNull(helper);
        assertTrue((helper.access & Opcodes.ACC_PUBLIC) != 0);

        MethodNode locked = ClassTweakerTest.findMethod(node, "locked", "()V");
        assertNotNull(locked);
        assertTrue((locked.access & Opcodes.ACC_FINAL) == 0);
        assertTrue((locked.access & Opcodes.ACC_PROTECTED) != 0);
        assertTrue((locked.access & Opcodes.ACC_PRIVATE) == 0);

        // Check INVOKESPECIAL -> INVOKEVIRTUAL rewrites
        MethodNode caller = ClassTweakerTest.findMethod(node, "callAll", "()I");
        assertNotNull(caller);
        for (AbstractInsnNode insn = caller.instructions.getFirst(); insn != null; insn = insn.getNext()) {
            if (insn instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode)insn;
                if ("<init>".equals(call.name)) {
                    assertEquals("Constructor call must remain INVOKESPECIAL", Opcodes.INVOKESPECIAL, call.getOpcode());
                } else if ("hashCode".equals(call.name)) {
                    assertEquals("Super call must remain INVOKESPECIAL", Opcodes.INVOKESPECIAL, call.getOpcode());
                } else if ("helper".equals(call.name) || "locked".equals(call.name)) {
                    assertEquals("Widened private method call must become INVOKEVIRTUAL", Opcodes.INVOKEVIRTUAL, call.getOpcode());
                }
            }
        }

        // Interfaces (no duplicate Existing)
        assertEquals(Arrays.asList("com/example/Existing", "com/example/Injected"), node.interfaces);
    }

    @Test
    public void testSideFilteredAccessAndInterfaces() {
        String json = "{\n"
                + "  \"access\": {\n"
                + "    \"accessible\": {\n"
                + "      \"common\": [\"com.example.Target#secret\"],\n"
                + "      \"client\": [\"com.example.Target#helper(I)I\"]\n"
                + "    },\n"
                + "    \"server\": {\n"
                + "      \"mutable\": [\"com.example.Target#constant\"]\n"
                + "    }\n"
                + "  },\n"
                + "  \"interfaces\": {\n"
                + "    \"common\": {\"com.example.Target\": [\"com.example.CommonIface\"]},\n"
                + "    \"client\": {\"com.example.Target\": [\"com.example.ClientIface\"]},\n"
                + "    \"server\": {\"com.example.Target\": [\"com.example.ServerIface\"]}\n"
                + "  }\n"
                + "}";

        Set<String> clientSides = Collections.singleton("client");
        AccessConfig clientCfg = ClassTweaker.parseConfig(json, clientSides);
        ClassNode clientNode = ClassTweakerTest.readClass(
                ClassTweaker.transformClass(ClassTweakerTest.buildSampleClass(), clientCfg));

        assertTrue((ClassTweakerTest.findField(clientNode, "secret").access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((ClassTweakerTest.findMethod(clientNode, "helper", "(I)I").access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((ClassTweakerTest.findField(clientNode, "constant").access & Opcodes.ACC_FINAL) != 0);
        assertTrue(clientNode.interfaces.contains("com/example/CommonIface"));
        assertTrue(clientNode.interfaces.contains("com/example/ClientIface"));
        assertFalse(clientNode.interfaces.contains("com/example/ServerIface"));

        AccessConfig serverCfg = ClassTweaker.parseConfig(json, Collections.singleton("server"));
        ClassNode serverNode = ClassTweakerTest.readClass(
                ClassTweaker.transformClass(ClassTweakerTest.buildSampleClass(), serverCfg));

        assertTrue((ClassTweakerTest.findField(serverNode, "secret").access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue((ClassTweakerTest.findMethod(serverNode, "helper", "(I)I").access & Opcodes.ACC_PRIVATE) != 0);
        assertTrue((ClassTweakerTest.findField(serverNode, "constant").access & Opcodes.ACC_FINAL) == 0);
        assertTrue(serverNode.interfaces.contains("com/example/CommonIface"));
        assertTrue(serverNode.interfaces.contains("com/example/ServerIface"));
        assertFalse(serverNode.interfaces.contains("com/example/ClientIface"));
    }

    @Test
    public void testApplyToJar() throws IOException {
        Path tempDir = Files.createTempDirectory("classtweaker-test");
        Path inputJar = tempDir.resolve("in.jar");
        Path outputJar = tempDir.resolve("out.jar");

        byte[] sampleClass = ClassTweakerTest.buildSampleClass();
        byte[] resourceBytes = "hello-resource".getBytes(StandardCharsets.UTF_8);

        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(inputJar))) {
            zos.putNextEntry(new ZipEntry("com/example/Target.class"));
            zos.write(sampleClass);
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("META-INF/data.txt"));
            zos.write(resourceBytes);
            zos.closeEntry();
        }

        AccessConfig config = ClassTweaker.parseConfig(
                "{\"access\":{\"mutable\":[\"com.example.Target#constant\"]},"
                        + "\"interfaces\":{\"com.example.Target\":[\"com.example.JarIface\"]}}");
        ClassTweaker.applyToJar(inputJar, outputJar, config);

        byte[] outClass = null;
        byte[] outResource = null;
        try (ZipInputStream zis = new ZipInputStream(Files.newInputStream(outputJar))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if ("com/example/Target.class".equals(entry.getName())) {
                    outClass = ClassTweakerTest.readAll(zis);
                } else if ("META-INF/data.txt".equals(entry.getName())) {
                    outResource = ClassTweakerTest.readAll(zis);
                }
                zis.closeEntry();
            }
        }

        assertNotNull(outClass);
        assertArrayEquals(resourceBytes, outResource);

        ClassNode node = ClassTweakerTest.readClass(outClass);
        assertTrue((ClassTweakerTest.findField(node, "constant").access & Opcodes.ACC_FINAL) == 0);
        assertTrue(node.interfaces.contains("com/example/JarIface"));
    }

    @Test
    public void testProgrammaticWithInterfacesAndMerge() {
        AccessConfig accessOnly = ClassTweaker.parseConfig(
                "{\"access\":{\"accessible\":[\"com.example.Target#secret\"]}}");
        AccessConfig ifacesOnly = AccessConfig.withInterfaces(
                Collections.singletonMap("com.example.Target", Arrays.asList("com.example.ProgA", "com.example.ProgB")));
        AccessConfig merged = accessOnly.merge(ifacesOnly);

        ClassNode node = ClassTweakerTest.readClass(
                ClassTweaker.transformClass(ClassTweakerTest.buildSampleClass(), merged));
        assertTrue((ClassTweakerTest.findField(node, "secret").access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue(node.interfaces.contains("com/example/ProgA"));
        assertTrue(node.interfaces.contains("com/example/ProgB"));

        AccessConfig added = accessOnly.withAddedInterfaces(
                Collections.singletonMap("com.example.Target", Collections.singletonList("com.example.Added")));
        ClassNode addedNode = ClassTweakerTest.readClass(
                ClassTweaker.transformClass(ClassTweakerTest.buildSampleClass(), added));
        assertTrue((ClassTweakerTest.findField(addedNode, "secret").access & Opcodes.ACC_PUBLIC) != 0);
        assertTrue(addedNode.interfaces.contains("com/example/Added"));
    }

    @Test
    public void testSilentSkipMissingAccessTargets() {
        String json = "{\n"
                + "  \"access\": {\n"
                + "    \"accessible\": [\n"
                + "      \"com.example.DoesNotExist\",\n"
                + "      \"com.example.Target#missingField\",\n"
                + "      \"com.example.Target#missingMethod(I)V\"\n"
                + "    ],\n"
                + "    \"mutable\": [\"com.example.Target#noSuchFinal\"],\n"
                + "    \"extendable\": [\"com.example.MissingClass#foo\"]\n"
                + "  }\n"
                + "}";
        AccessConfig config = ClassTweaker.parseConfig(json);
        byte[] original = ClassTweakerTest.buildSampleClass();
        byte[] result = ClassTweaker.transformClass(original, config);
        // No exception, no modification when only missing members matched
        assertArrayEquals(original, result);
    }

    @Test
    public void testClassSignatureMultiDimArrayAndBoundOrder() {
        org.spongepowered.asm.util.ClassSignature sig = org.spongepowered.asm.util.ClassSignature.of(
                "Ljava/lang/Object;Ljava/util/List<[[Ljava/lang/String;>;");
        assertTrue("Expected [[Ljava/lang/String; in signature: " + sig,
                sig.toString().contains("[[Ljava/lang/String;"));

        org.spongepowered.asm.util.ClassSignature genericSig = org.spongepowered.asm.util.ClassSignature.of(
                "<T:Ljava/lang/Object;U:TT;>Ljava/lang/Object;");
        assertTrue("Expected type variable bound U:TT; in signature: " + genericSig,
                genericSig.toString().contains("U:TT;") || genericSig.toString().contains("U::TT;"));
    }

    @Test
    public void testBytecodeOpcodeNamesWithoutReflection() {
        assertEquals("INVOKEVIRTUAL", org.spongepowered.asm.util.Bytecode.getOpcodeName(Opcodes.INVOKEVIRTUAL));
        assertEquals("RETURN", org.spongepowered.asm.util.Bytecode.getOpcodeName(Opcodes.RETURN));
        assertEquals("UNKNOWN", org.spongepowered.asm.util.Bytecode.getOpcodeName(-1));
        assertEquals(Opcodes.INVOKEVIRTUAL, org.spongepowered.asm.util.Bytecode.parseOpcodeName("INVOKEVIRTUAL"));
        assertEquals(Opcodes.RETURN, org.spongepowered.asm.util.Bytecode.parseOpcodeName("Opcodes.RETURN"));
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        byte[] buf = new byte[1024];
        int n;
        while ((n = in.read(buf)) != -1) {
            baos.write(buf, 0, n);
        }
        return baos.toByteArray();
    }

}
