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
package org.spongepowered.tools.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.spongepowered.asm.logging.Level;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.service.IMixinScope;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.service.MixinService;
import org.spongepowered.asm.service.ServiceNotAvailableError;
import org.spongepowered.asm.util.Constants;

/**
 * Class loader that is used to load fake mixin classes so that they can be
 * re-defined.
 */
class MixinAgentClassLoader extends ClassLoader {

    /**
     * Composite key pairing a container scope with a target class name.
     * Kept separate from {@code ScopeKey} because the agent source set targets Java 6.
     */
    static final class TargetKey {
        final IMixinScope scope;
        final String name;

        TargetKey(IMixinScope scope, String name) {
            this.scope = scope;
            this.name = name;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (!(obj instanceof TargetKey)) {
                return false;
            }
            TargetKey other = (TargetKey)obj;
            boolean nameEq = this.name == other.name || (this.name != null && this.name.equals(other.name));
            boolean scopeEq = this.scope == other.scope || (this.scope != null && this.scope.equals(other.scope));
            return nameEq && scopeEq;
        }

        @Override
        public int hashCode() {
            int result = this.scope != null ? this.scope.hashCode() : 0;
            result = 31 * result + (this.name != null ? this.name.hashCode() : 0);
            return result;
        }
    }

    /**
     * Stored original bytecode entry for a target class in a specific scope.
     */
    static final class TargetEntry {
        final IMixinScope scope;
        final String name;
        final byte[] bytecode;

        TargetEntry(IMixinScope scope, String name, byte[] bytecode) {
            this.scope = scope;
            this.name = name;
            this.bytecode = bytecode;
        }
    }

    /**
     * Mapping of mixin classes to their fake classes
     */
    private Map<Class<?>, byte[]> mixins = new ConcurrentHashMap<Class<?>, byte[]>();

    /**
     * Mapping that keeps track of original bytecode for classes targeted by
     * mixins, keyed by (scope, name) for multi-container isolation.
     */
    private Map<TargetKey, byte[]> targets = new HashMap<TargetKey, byte[]>();

    /**
     * Add a fake mixin class
     *
     * @param name Name of the fake class
     */
    void addMixinClass(String name) {
        synchronized (this) {
            if (this.findLoadedClass(name) != null) {
                return;
            }
            MixinAgentClassLoader.log(Level.DEBUG, "Mixin class {} added to class loader", name);
            try {
                byte[] bytes = this.materialise(name);
                Class<?> clazz = this.defineClass(name, bytes, 0, bytes.length);
                // apparently the class needs to be instantiated at least once
                // to be including in list returned by allClasses() method in jdi api
                clazz.getDeclaredConstructor().newInstance();
                this.mixins.put(clazz, bytes);
            } catch (Throwable e) {
                MixinAgentClassLoader.log(Level.ERROR, "Catching {}", e);
            }
        }
    }

    /**
     * Registers the bytecode for a class targeted by a mixin
     *
     * @param name Name of the target class
     * @param classNode ASM tree node of the target class
     */
    void addTargetClass(String name, ClassNode classNode) {
        this.addTargetClass(null, name, classNode);
    }

    /**
     * Registers the original bytecode for a target class in the specified scope.
     *
     * @param scope Container scope handle, or {@code null} for unscoped
     * @param name Name of the target class
     * @param classNode ASM tree node of the target class
     */
    void addTargetClass(IMixinScope scope, String name, ClassNode classNode) {
        synchronized (this.targets) {
            TargetKey key = new TargetKey(scope, name);
            if (this.targets.containsKey(key)) {
                return;
            }
            try {
                ClassWriter cw = new ClassWriter(0);
                classNode.accept(cw);
                this.targets.put(key, cw.toByteArray());
            } catch (Exception ex) {
                MixinAgentClassLoader.log(Level.ERROR, "Error storing original class bytecode for {} in mixin hotswap agent. {}: {}",
                        name, ex.getClass().getName(), ex.getMessage());
                MixinAgentClassLoader.log(Level.DEBUG, ex.toString());
            }
        }
    }

    /**
     * Updates the cached original bytecode for an already-registered target class after redefine.
     *
     * @param scope Container scope handle, or {@code null} for unscoped
     * @param name Name of the target class
     * @param bytecode Updated un-mixed target bytecode
     */
    void updateTargetClass(IMixinScope scope, String name, byte[] bytecode) {
        synchronized (this.targets) {
            TargetKey key = new TargetKey(scope, name);
            if (this.targets.containsKey(key)) {
                this.targets.put(key, bytecode);
                return;
            }
            if (scope == null) {
                TargetKey uniqueMatch = null;
                for (TargetKey existing : this.targets.keySet()) {
                    if (name.equals(existing.name)) {
                        if (uniqueMatch != null) {
                            return;
                        }
                        uniqueMatch = existing;
                    }
                }
                if (uniqueMatch != null) {
                    this.targets.put(uniqueMatch, bytecode);
                }
            }
        }
    }

    /**
     * Gets the bytecode for a fake mixin class
     *
     * @param clazz Mixin class
     * @return Bytecode of the fake mixin class
     */
    byte[] getFakeMixinBytecode(Class<?> clazz) {
        return this.mixins.get(clazz);
    }

    /**
     * Gets the original bytecode for a target class
     *
     * @param name Name of the target class
     * @return Original bytecode
     */
    byte[] getOriginalTargetBytecode(String name) {
        synchronized (this.targets) {
            byte[] direct = this.targets.get(new TargetKey(null, name));
            if (direct != null) {
                return direct;
            }
            byte[] uniqueMatch = null;
            for (Map.Entry<TargetKey, byte[]> e : this.targets.entrySet()) {
                if (name.equals(e.getKey().name)) {
                    if (uniqueMatch != null) {
                        return null;
                    }
                    uniqueMatch = e.getValue();
                }
            }
            return uniqueMatch;
        }
    }

    /**
     * Gets all registered original target bytecode entries matching {@code name} across scopes.
     *
     * @param name Name of the target class
     * @return List of matching target entries
     */
    List<TargetEntry> getOriginalTargetEntries(String name) {
        synchronized (this.targets) {
            List<TargetEntry> result = new ArrayList<TargetEntry>();
            for (Map.Entry<TargetKey, byte[]> e : this.targets.entrySet()) {
                if (name.equals(e.getKey().name)) {
                    result.add(new TargetEntry(e.getKey().scope, e.getKey().name, e.getValue()));
                }
            }
            return result;
        }
    }

    /**
     * Generates the simplest possible class that is instantiable
     *
     * @param name Name of the generated class
     * @return Bytecode of the generated class
     */
    private byte[] materialise(String name) {
        ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(MixinEnvironment.getCompatibilityLevel().getClassVersion(), Opcodes.ACC_PUBLIC, name.replace('.', '/'), null,
                Type.getInternalName(Object.class), null);

        // create init method
        MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, Constants.CTOR, "()V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL, Type.getInternalName(Object.class), Constants.CTOR, "()V", false);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    /**
     * Wrapper for logger since we can't access the log abstraction in premain
     *
     * @param level the logging level
     * @param message the message to log
     * @param params parameters to the message
     */
    public static void log(Level level, String message, Object... params) {
        try {
            MixinService.getService().getLogger("mixin.agent").log(level, message, params);
        } catch (ServiceNotAvailableError err) {
            System.err.printf("MixinAgent: %s: %s", level.name(), String.format(message, params));
        }
    }

}