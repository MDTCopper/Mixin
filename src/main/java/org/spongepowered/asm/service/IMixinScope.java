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
package org.spongepowered.asm.service;

/**
 * Represents an isolated class/resource container scope for multi-container single-engine
 * Mixin operation.
 *
 * <p>Implementations must provide consistent {@link #equals(Object)} and {@link #hashCode()}
 * so that {@link org.spongepowered.asm.mixin.transformer.ClassInfo} caches and coprocessor
 * tables deduplicate entries belonging to the same underlying container.</p>
 */
public interface IMixinScope {

    /**
     * Raw (untransformed) class bytecode paired with the owning {@link IMixinScope} that defines it.
     */
    public static final class ScopedBytecode {

        /**
         * Raw class bytecode
         */
        public final byte[] bytecode;

        /**
         * Defining scope that owns the resolved class, or {@code null} for a flat classpath
         */
        public final IMixinScope scope;

        /**
         * Create a scoped bytecode pair.
         *
         * @param bytecode raw class bytecode
         * @param scope defining scope that owns the class, or {@code null}
         */
        public ScopedBytecode(byte[] bytecode, IMixinScope scope) {
            this.bytecode = bytecode;
            this.scope = scope;
        }

    }

    /**
     * Returns a display/identifier name for this scope (for example a container id).
     *
     * @return scope name, or {@code null} if unnamed
     */
    public String getName();

    /**
     * Resolves raw (untransformed) bytecode for a class visible from this scope, paired with
     * the owning scope that defines it. {@code name} uses dot-separated binary class name format.
     *
     * @param name dot-separated class name
     * @return resolved bytecode and owning scope, or {@code null} if not found
     */
    public default ScopedBytecode resolveBytecode(String name) {
        return null;
    }

    /**
     * Loads a class visible from this scope (own classes or accessible dependencies).
     *
     * @param name dot-separated class name
     * @return loaded class, or {@code null} if not found
     */
    public default Class<?> findClass(String name) {
        return null;
    }

    /**
     * Loads a class defined directly by this scope (without falling back to dependencies).
     *
     * @param name dot-separated class name
     * @return loaded class, or {@code null} if not found
     */
    public default Class<?> findOwnClass(String name) {
        return null;
    }

    /**
     * Loads a Mixin plugin or helper class (such as {@code IMixinConfigPlugin}, custom
     * {@code InjectionPoint}, {@code IMixinErrorHandler}, or config extension) in an isolated
     * non-mixin classloader without triggering Mixin transformations or target container loading.
     *
     * @param name dot-separated class name
     * @return loaded class, or {@code null} if not found
     */
    public default Class<?> findPluginClass(String name) {
        return this.findClass(name);
    }

}
