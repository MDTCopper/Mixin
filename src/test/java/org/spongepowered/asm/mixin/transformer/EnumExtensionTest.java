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
package org.spongepowered.asm.mixin.transformer;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;
import java.util.SortedSet;
import java.util.TreeSet;

import org.junit.BeforeClass;
import org.junit.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.MixinService;

import com.google.gson.Gson;

/**
 * Unit tests verifying Fabric-ported Enum Extension in Copper Mixin.
 */
public class EnumExtensionTest {

    public enum TargetEnum {
        ALPHA("alpha", 1),
        BETA("beta", 2);

        private final String label;
        private final int code;

        TargetEnum(String label, int code) {
            this.label = label;
            this.code = code;
        }

        public String getLabel() {
            return this.label;
        }

        public int getCode() {
            return this.code;
        }
    }

    @Mixin(TargetEnum.class)
    public enum TargetEnumExt {
        EXTRA_A("extra-a", 10),
        EXTRA_B("extra-b", 20);

        TargetEnumExt(String label, int code) {
        }
    }

    @BeforeClass
    public static void setUpMixin() {
        MixinBootstrap.init();
    }

    @Test
    public void testEnumExtensionWithConstructorArgs() throws Exception {
        IMixinService service = MixinService.getService();
        MixinEnvironment env = MixinEnvironment.getDefaultEnvironment();

        String json = "{"
                + "\"required\": true,"
                + "\"package\": \"org.spongepowered.asm.mixin.transformer\","
                + "\"compatibilityLevel\": \"JAVA_17\","
                + "\"mixins\": [\"EnumExtensionTest$TargetEnumExt\"]"
                + "}";
        MixinConfig config = new Gson().fromJson(json, MixinConfig.class);
        Method onLoad = MixinConfig.class.getDeclaredMethod("onLoad",
                IMixinService.class, String.class, MixinEnvironment.class, IMixinConfigSource.class);
        onLoad.setAccessible(true);
        assertTrue((Boolean) onLoad.invoke(config, service, "enumext.mixins.json", env, null));
        SyntheticClassRegistry registry = new SyntheticClassRegistry();
        Extensions extensions = new Extensions(registry);
        extensions.add(new org.spongepowered.asm.mixin.transformer.ext.extensions.ExtensionClassExporter(env));
        extensions.add(new InnerClassGenerator(info -> {}, new MixinCoprocessorNestHost()));
        config.onSelect();
        config.prepare(extensions);

        String targetName = TargetEnum.class.getName();
        ClassNode targetNode = service.getBytecodeProvider().getClassNode(targetName);
        SortedSet<MixinInfo> mixins = new TreeSet<>(config.getMixinsFor(targetName));
        assertEquals(1, mixins.size());

        MixinInfo info = mixins.first();
        assertEquals(MixinInfo.Variant.ENUM_EXTENSION, MixinInfo.getVariant(info.getClassInfo()));

        TargetClassContext targetContext = new TargetClassContext(
                env,
                extensions,
                java.util.UUID.randomUUID().toString(),
                targetName,
                targetNode,
                mixins
        );
        targetContext.applyMixins();

        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        targetNode.accept(writer);
        byte[] transformedBytes = writer.toByteArray();

        ClassLoader isolatedLoader = new ClassLoader(EnumExtensionTest.class.getClassLoader()) {
            @Override
            protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
                if (name.equals(targetName)) {
                    Class<?> defined = this.findLoadedClass(name);
                    if (defined == null) {
                        defined = this.defineClass(name, transformedBytes, 0, transformedBytes.length);
                    }
                    if (resolve) {
                        this.resolveClass(defined);
                    }
                    return defined;
                }
                return super.loadClass(name, resolve);
            }
        };

        Class<?> extEnumClass = isolatedLoader.loadClass(targetName);
        assertTrue(extEnumClass.isEnum());

        Method valuesMethod = extEnumClass.getMethod("values");
        Method valueOfMethod = extEnumClass.getMethod("valueOf", String.class);
        Method getLabelMethod = extEnumClass.getMethod("getLabel");
        Method getCodeMethod = extEnumClass.getMethod("getCode");

        Enum<?>[] values = (Enum<?>[]) valuesMethod.invoke(null);
        assertEquals(4, values.length);

        assertEquals("ALPHA", values[0].name());
        assertEquals("BETA", values[1].name());
        assertEquals("EXTRA_A", values[2].name());
        assertEquals("EXTRA_B", values[3].name());

        for (int i = 0; i < values.length; i++) {
            assertEquals(i, values[i].ordinal());
        }

        Enum<?> extraA = (Enum<?>) valueOfMethod.invoke(null, "EXTRA_A");
        Enum<?> extraB = (Enum<?>) valueOfMethod.invoke(null, "EXTRA_B");
        assertSame(values[2], extraA);
        assertSame(values[3], extraB);

        assertEquals("alpha", getLabelMethod.invoke(values[0]));
        assertEquals(1, getCodeMethod.invoke(values[0]));
        assertEquals("beta", getLabelMethod.invoke(values[1]));
        assertEquals(2, getCodeMethod.invoke(values[1]));
        assertEquals("extra-a", getLabelMethod.invoke(extraA));
        assertEquals(10, getCodeMethod.invoke(extraA));
        assertEquals("extra-b", getLabelMethod.invoke(extraB));
        assertEquals(20, getCodeMethod.invoke(extraB));
    }
}
