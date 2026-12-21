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
package org.spongepowered.asm.mixin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Method;

import org.junit.BeforeClass;
import org.junit.Test;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.extensibility.IEnvironmentTokenProvider;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;
import org.spongepowered.asm.mixin.transformer.Config;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.MixinService;
import org.spongepowered.asm.util.ConstraintParser;
import org.spongepowered.asm.util.ITokenProvider;
import org.spongepowered.asm.util.throwables.ConstraintViolationException;

import com.google.gson.Gson;

/**
 * Unit tests for namespaced token providers and declarative
 * {@code options.mixin.tokenProviders} registration.
 */
public class NamespacedTokenProviderTest {

    public static class GlobalProvider implements IEnvironmentTokenProvider {
        @Override
        public int getPriority() {
            return IEnvironmentTokenProvider.DEFAULT_PRIORITY;
        }

        @Override
        public Integer getToken(String token, MixinEnvironment env) {
            if ("GLOBAL_ONLY".equals(token)) {
                return Integer.valueOf(42);
            }
            if ("JAVA".equals(token)) {
                return Integer.valueOf(17);
            }
            return null;
        }
    }

    public static class ModAProvider implements IEnvironmentTokenProvider {
        @Override
        public int getPriority() {
            return IEnvironmentTokenProvider.DEFAULT_PRIORITY;
        }

        @Override
        public Integer getToken(String token, MixinEnvironment env) {
            if ("API_VER".equals(token)) {
                return Integer.valueOf(3);
            }
            if ("FEATURE_X".equals(token)) {
                return Integer.valueOf(1);
            }
            if ("JAVA".equals(token)) {
                return Integer.valueOf(99);
            }
            return null;
        }
    }

    public static class ModBProvider implements IEnvironmentTokenProvider {
        @Override
        public int getPriority() {
            return IEnvironmentTokenProvider.DEFAULT_PRIORITY;
        }

        @Override
        public Integer getToken(String token, MixinEnvironment env) {
            if ("API_VER".equals(token)) {
                return Integer.valueOf(1);
            }
            return null;
        }
    }

    public static class ColonNamespaceProvider implements IEnvironmentTokenProvider {
        @Override
        public int getPriority() {
            return IEnvironmentTokenProvider.DEFAULT_PRIORITY;
        }

        @Override
        public Integer getToken(String token, MixinEnvironment env) {
            if ("TOKEN".equals(token)) {
                return Integer.valueOf(5);
            }
            return null;
        }
    }

    public static class DeclarativeProvider implements IEnvironmentTokenProvider {
        @Override
        public int getPriority() {
            return IEnvironmentTokenProvider.DEFAULT_PRIORITY;
        }

        @Override
        public Integer getToken(String token, MixinEnvironment env) {
            if ("DECL_FLAG".equals(token)) {
                return Integer.valueOf(7);
            }
            return null;
        }
    }

    private static MixinEnvironment env;

    @BeforeClass
    public static void setUp() {
        MixinBootstrap.init();
        env = MixinEnvironment.getDefaultEnvironment();
        env.registerTokenProvider(new GlobalProvider());
        env.registerTokenProvider("mod-a", new ModAProvider());
        env.registerTokenProvider("mod-b", new ModBProvider());
        env.registerTokenProvider("author:mod-a", new ColonNamespaceProvider());
    }

    @Test
    public void testOwnTokenResolvedWithoutPrefix() throws Exception {
        ITokenProvider modA = env.getTokenProvider("mod-a");
        ConstraintParser.parse("FEATURE_X(1+)").check(modA);
        assertEquals(Integer.valueOf(1), modA.getToken("FEATURE_X"));
    }

    @Test
    public void testSameTokenNameAcrossModsNoCollision() {
        ITokenProvider modA = env.getTokenProvider("mod-a");
        ITokenProvider modB = env.getTokenProvider("mod-b");
        assertEquals(Integer.valueOf(3), modA.getToken("API_VER"));
        assertEquals(Integer.valueOf(1), modB.getToken("API_VER"));
        assertEquals(Integer.valueOf(3), env.getToken("mod-a:API_VER"));
        assertEquals(Integer.valueOf(1), env.getToken("mod-b:API_VER"));
    }

    @Test
    public void testCrossModReferenceWithPrefix() throws Exception {
        ITokenProvider modB = env.getTokenProvider("mod-b");
        ConstraintParser.parse("mod-a:API_VER(2+)").check(modB);
    }

    @Test(expected = ConstraintViolationException.class)
    public void testUnrelatedModCannotSeeOtherModTokenWithoutPrefix() throws Exception {
        ITokenProvider otherMod = env.getTokenProvider("mod-c");
        ConstraintParser.parse("FEATURE_X(1+)").check(otherMod);
    }

    @Test(expected = ConstraintViolationException.class)
    public void testExplicitNamespaceDoesNotFallBackToGlobal() throws Exception {
        ITokenProvider modA = env.getTokenProvider("mod-a");
        assertNull(env.getToken("mod-a:GLOBAL_ONLY"));
        ConstraintParser.parse("mod-a:GLOBAL_ONLY()").check(modA);
    }

    @Test
    public void testGlobalTokenAccessibleFromAnyMod() throws Exception {
        ITokenProvider modA = env.getTokenProvider("mod-a");
        ITokenProvider modC = env.getTokenProvider("mod-c");
        // mod-a shadows JAVA=99 locally, while :JAVA explicitly queries global (17)
        assertEquals(Integer.valueOf(99), modA.getToken("JAVA"));
        assertEquals(Integer.valueOf(17), modA.getToken(":JAVA"));
        assertEquals(Integer.valueOf(42), modA.getToken(":GLOBAL_ONLY"));
        assertNull(modA.getToken(":FEATURE_X"));
        ConstraintParser.parse("JAVA(99);:JAVA(17);GLOBAL_ONLY(42);:GLOBAL_ONLY(42)").check(modA);
        ConstraintParser.parse("JAVA(17);:JAVA(17);GLOBAL_ONLY(42)").check(modC);
    }

    @Test(expected = ConstraintViolationException.class)
    public void testLeadingColonDoesNotReadOwnNamespace() throws Exception {
        ITokenProvider modA = env.getTokenProvider("mod-a");
        ConstraintParser.parse(":FEATURE_X(1+)").check(modA);
    }

    @Test
    public void testNamespaceContainingColonSplitsAtLastColon() throws Exception {
        ITokenProvider modC = env.getTokenProvider("mod-c");
        ConstraintParser.parse("author:mod-a:TOKEN(1+)").check(modC);
        assertEquals(Integer.valueOf(5), env.getToken("author:mod-a:TOKEN"));
    }

    @Test
    public void testDeclarativeTokenProvidersInConfigJson() throws Exception {
        IMixinService service = MixinService.getService();
        String json = "{"
                + "\"package\": \"org.spongepowered.asm.mixin\","
                + "\"options\": {"
                + "  \"mixin\": {"
                + "    \"tokenProviders\": [\"" + DeclarativeProvider.class.getName() + "\"]"
                + "  }"
                + "}"
                + "}";
        IMixinConfigSource source = new IMixinConfigSource() {
            @Override
            public String getId() {
                return "decl-mod";
            }

            @Override
            public String getDescription() {
                return "decl-mod test source";
            }
        };

        Class<?> configClass = Class.forName("org.spongepowered.asm.mixin.transformer.MixinConfig");
        Object config = new Gson().fromJson(json, configClass);
        Method onLoad = configClass.getDeclaredMethod("onLoad",
                IMixinService.class, String.class, MixinEnvironment.class, IMixinConfigSource.class);
        onLoad.setAccessible(true);
        assertTrue((Boolean) onLoad.invoke(config, service, "decl-mod.mixins.json", env, source));

        assertEquals(Integer.valueOf(7), env.getToken("DECL_FLAG", "decl-mod"));
        assertEquals(Integer.valueOf(7), env.getToken("decl-mod:DECL_FLAG"));
        assertNull(env.getToken("DECL_FLAG", "other-mod"));
        ConstraintParser.parse("DECL_FLAG(7)").check(env.getTokenProvider("decl-mod"));
        ConstraintParser.parse("decl-mod:DECL_FLAG(7)").check(env.getTokenProvider("other-mod"));

        // Silence unused import if Config isn't directly referenced
        assertTrue(Config.class != null);
    }

}
