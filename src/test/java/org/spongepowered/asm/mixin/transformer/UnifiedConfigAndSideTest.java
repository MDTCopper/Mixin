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
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.BeforeClass;
import org.junit.Test;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.refmap.ReferenceMapper;
import org.spongepowered.asm.service.IMixinAuditTrail;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassTracker;
import org.spongepowered.asm.service.ITransformerProvider;
import org.spongepowered.asm.service.MixinServiceAbstract;
import org.spongepowered.asm.launch.platform.container.IContainerHandle;
import org.spongepowered.asm.tweaker.AccessConfig;

import com.google.gson.Gson;

/**
 * Unit tests for unified V1 {@link MixinConfig} parsing and side detection.
 */
public class UnifiedConfigAndSideTest {

    @BeforeClass
    public static void setUpMixin() {
        MixinBootstrap.init();
    }

    private static MixinConfig parseAndLoad(String json, IMixinService service) throws Exception {
        MixinConfig config = new Gson().fromJson(json, MixinConfig.class);
        Method onLoad = MixinConfig.class.getDeclaredMethod("onLoad",
                IMixinService.class, String.class, MixinEnvironment.class,
                org.spongepowered.asm.mixin.extensibility.IMixinConfigSource.class);
        onLoad.setAccessible(true);
        boolean ok = (Boolean)onLoad.invoke(config, service, "test.mixins.json",
                MixinEnvironment.getDefaultEnvironment(), null);
        assertTrue(ok);
        config.onSelect();
        return config;
    }

    private static IMixinService createStubService(final String sideName, final Set<String> activeSides) {
        return new MixinServiceAbstract() {
            @Override
            public String getName() {
                return "stub";
            }

            @Override
            public boolean isValid() {
                return true;
            }

            @Override
            public IClassProvider getClassProvider() {
                return null;
            }

            @Override
            public IClassBytecodeProvider getBytecodeProvider() {
                return null;
            }

            @Override
            public ITransformerProvider getTransformerProvider() {
                return null;
            }

            @Override
            public IClassTracker getClassTracker() {
                return null;
            }

            @Override
            public IMixinAuditTrail getAuditTrail() {
                return null;
            }

            @Override
            public java.util.Collection<String> getPlatformAgents() {
                return Collections.emptyList();
            }

            @Override
            public IContainerHandle getPrimaryContainer() {
                return null;
            }

            @Override
            public InputStream getResourceAsStream(String name) {
                return new ByteArrayInputStream(new byte[0]);
            }

            @Override
            public String getSideName() {
                return sideName;
            }

            @Override
            public Set<String> getActiveSides() {
                return activeSides != null ? activeSides : super.getActiveSides();
            }
        };
    }

    @Test
    public void testGetSideNameIsNonFinal() throws Exception {
        Method m = MixinServiceAbstract.class.getMethod("getSideName");
        assertFalse("MixinServiceAbstract.getSideName() must not be final", Modifier.isFinal(m.getModifiers()));

        IMixinService clientService = UnifiedConfigAndSideTest.createStubService("CLIENT", null);
        assertEquals(Collections.singleton("client"), clientService.getActiveSides());

        IMixinService serverService = UnifiedConfigAndSideTest.createStubService("SERVER", null);
        assertEquals(Collections.singleton("server"), serverService.getActiveSides());

        IMixinService unknownService = UnifiedConfigAndSideTest.createStubService("UNKNOWN", null);
        assertTrue(unknownService.getActiveSides().isEmpty());
    }

    @Test
    public void testUnifiedConfigFlatMixinsAndLegacyKeysIgnored() throws Exception {
        String json = "{\n"
                + "  \"refmap\": \"legacy.refmap.json\",\n"
                + "  \"refmapWrapper\": \"LegacyWrapper\",\n"
                + "  \"minVersion\": \"0.99.99\",\n"
                + "  \"compatibilityLevel\": \"INVALID_LEVEL\",\n"
                + "  \"requiredFeatures\": [\"NON_EXISTENT\"],\n"
                + "  \"target\": \"@env(PREINIT)\",\n"
                + "  \"parent\": \"missing-parent.json\",\n"
                + "  \"setSourceFile\": true,\n"
                + "  \"verbose\": true,\n"
                + "  \"package\": \"com.example.mixins\",\n"
                + "  \"mixins\": [\"FooMixin\", \"BarMixin\"],\n"
                + "  \"access\": {\"accessible\": [\"com.example.Target\"]},\n"
                + "  \"interfaces\": {\"com.example.Target\": [\"com.example.Tag\"]}\n"
                + "}";

        IMixinService service = UnifiedConfigAndSideTest.createStubService("CLIENT", null);
        MixinConfig config = UnifiedConfigAndSideTest.parseAndLoad(json, service);

        assertTrue("required should default to true", config.isRequired());
        assertEquals(1000, config.getPriority());
        assertEquals(1000, config.getDefaultMixinPriority());
        assertFalse("shouldSetSourceFile legacy option removed", config.shouldSetSourceFile());
        assertEquals(ReferenceMapper.DEFAULT_MAPPER, config.getReferenceMapper());
        assertEquals(Arrays.asList("com.example.mixins.FooMixin", "com.example.mixins.BarMixin"), config.getClasses());
        assertNotNull(config.getAccessConfig());
        assertTrue(config.getAccessConfig().targetsClass("com/example/Target"));
        assertTrue("interfaces JSON section should be ignored by MixinConfig",
                config.getAccessConfig().getInterfacesMap().isEmpty());
    }

    @Test
    public void testUnifiedConfigSideKeyedMixinsAndOptions() throws Exception {
        String json = "{\n"
                + "  \"package\": \"com.example.mixins\",\n"
                + "  \"mixins\": {\n"
                + "    \"common\": [\"CommonMixin\"],\n"
                + "    \"client\": [\"ClientMixin\"],\n"
                + "    \"server\": [\"ServerMixin\"]\n"
                + "  },\n"
                + "  \"options\": {\n"
                + "    \"mixin\": {\n"
                + "      \"required\": false,\n"
                + "      \"configPriority\": 500,\n"
                + "      \"mixinPriority\": 750,\n"
                + "      \"injectors\": {\n"
                + "        \"defaultRequire\": 1,\n"
                + "        \"defaultGroup\": \"grp\"\n"
                + "      },\n"
                + "      \"overwrites\": {\n"
                + "        \"conformVisibility\": true,\n"
                + "        \"requireAnnotations\": true\n"
                + "      }\n"
                + "    },\n"
                + "    \"access\": {\n"
                + "      \"futureFlag\": true,\n"
                + "      \"reservedNested\": {\"mode\": \"strict\"}\n"
                + "    }\n"
                + "  }\n"
                + "}";

        Set<String> sides = Collections.singleton("client");
        IMixinService service = UnifiedConfigAndSideTest.createStubService("CLIENT", sides);
        MixinConfig config = UnifiedConfigAndSideTest.parseAndLoad(json, service);

        assertFalse(config.isRequired());
        assertEquals(500, config.getPriority());
        assertEquals(750, config.getDefaultMixinPriority());
        assertEquals(1, config.getDefaultRequiredInjections());
        assertEquals("grp", config.getDefaultInjectorGroup());
        assertTrue(config.conformOverwriteVisibility());
        assertTrue(config.requireOverwriteAnnotations());
        assertEquals(3, config.getDeclaredMixinCount());

        // Side filter check via AccessConfig helper
        assertTrue(AccessConfig.isSideActive("common", sides));
        assertTrue(AccessConfig.isSideActive("client", sides));
        assertFalse(AccessConfig.isSideActive("server", sides));
    }

}
