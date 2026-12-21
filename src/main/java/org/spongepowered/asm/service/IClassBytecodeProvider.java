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

import java.io.IOException;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.ClassNode;

/**
 * Interface for object which can provide class bytecode
 */
public interface IClassBytecodeProvider {

    /**
     * Retrieve transformed class as an ASM tree
     * 
     * @param name full class name
     * @return tree
     * @throws ClassNotFoundException if class not found
     * @throws IOException propagated
     */
    public abstract ClassNode getClassNode(String name) throws ClassNotFoundException, IOException;

    /**
     * Retrieve transformed class as an ASM tree
     * 
     * @param name full class name
     * @param runTransformers true to run transformers when loading the class
     * @return tree
     * @throws ClassNotFoundException if class not found
     * @throws IOException propagated
     */
    public abstract ClassNode getClassNode(String name, boolean runTransformers) throws ClassNotFoundException, IOException;


    /**
     * Retrieve transformed class as an ASM tree
     * 
     * @param name full class name
     * @param runTransformers true to run transformers when loading the class
     * @param readerFlags Flags to pass in to ClassReader.accept
     * @return tree
     * @throws ClassNotFoundException if class not found
     * @throws IOException propagated
     */
    public abstract ClassNode getClassNode(String name, boolean runTransformers, int readerFlags) throws ClassNotFoundException, IOException;

    /**
     * A {@link ClassNode} paired with an opaque defining scope/container handle.
     * A {@code null} scope represents a flat classpath with no container isolation.
     */
    public static final class ScopedClassNode {
        /**
         * Resolved ASM class node
         */
        public final ClassNode node;

        /**
         * Opaque defining scope/container handle, or {@code null} for a flat classpath
         */
        public final IMixinScope scope;

        /**
         * Create a scoped class node pairing a class node with its defining scope.
         *
         * @param node resolved ASM class node
         * @param scope defining scope, or {@code null}
         */
        public ScopedClassNode(ClassNode node, IMixinScope scope) {
            this.node = node;
            this.scope = scope;
        }
    }

    /**
     * Retrieve a class node resolved from the given defining scope ({@code null} defers to the
     * active/root scope), together with the actual scope/container that owns the resolved class.
     *
     * <p>When a non-null {@link IMixinScope} is available, this default implementation resolves
     * raw bytecode via {@link IMixinScope#resolveBytecode(String)} and parses it with ASM.</p>
     *
     * @param name class name
     * @param fromScope defining scope to resolve from, or {@code null} to defer to the active/root scope
     * @param runTransformers whether to run class transformers
     * @param readerFlags {@link org.objectweb.asm.ClassReader} flags
     * @return resolved class node paired with its owning scope
     * @throws ClassNotFoundException if the class cannot be found
     * @throws IOException if reading the class bytecode fails
     */
    default ScopedClassNode getScopedClassNode(String name, IMixinScope fromScope, boolean runTransformers, int readerFlags)
            throws ClassNotFoundException, IOException {
        IMixinScope scope = fromScope != null ? fromScope : MixinScope.get();
        if (scope != null) {
            String normalized = name.startsWith("/") ? name.substring(1) : name;
            normalized = normalized.replace('/', '.');
            IMixinScope.ScopedBytecode resolved = scope.resolveBytecode(normalized);
            if (resolved == null || resolved.bytecode == null) {
                throw new ClassNotFoundException(name);
            }
            ClassReader reader = new ClassReader(resolved.bytecode);
            ClassNode node = new ClassNode();
            reader.accept(node, readerFlags);
            return new ScopedClassNode(node, resolved.scope);
        }
        return new ScopedClassNode(this.getClassNode(name, runTransformers, readerFlags), null);
    }

}
