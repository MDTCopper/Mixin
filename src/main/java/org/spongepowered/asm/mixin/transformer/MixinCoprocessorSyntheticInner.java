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

import java.util.HashSet;
import java.util.Set;

import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;
import org.spongepowered.asm.service.MixinService;

/**
 * Coprocessor which handles synthetic inner classes in mixins.
 */
class MixinCoprocessorSyntheticInner extends MixinCoprocessor {

    /**
     * Synthetic inner classes in mixins (keyed by target scope + class name)
     */
    private final Set<ScopeKey> syntheticInnerClasses = new HashSet<ScopeKey>();

    MixinCoprocessorSyntheticInner() {
    }
    
    @Override
    String getName() {
        return "syntheticinner";
    }
    
    @Override
    public void onInit(MixinInfo mixin) {
        Object scope = mixin.getClassInfo().getScope();
        for (String innerClass : mixin.getSyntheticInnerClasses()) {
            this.registerSyntheticInner(scope, innerClass.replace('/', '.'));
        }
    }

    void registerSyntheticInner(String className) {
        this.registerSyntheticInner(null, className);
    }

    void registerSyntheticInner(Object scope, String className) {
        this.syntheticInnerClasses.add(new ScopeKey(scope, className));
    }

    @Override
    ProcessResult process(String className, ClassNode classNode) {
        Object scope = MixinService.getService().getBytecodeProvider().getRootScope();
        boolean match = this.syntheticInnerClasses.contains(new ScopeKey(scope, className))
                || (scope != null && this.syntheticInnerClasses.contains(new ScopeKey(null, className)));
        if (!match) {
            return ProcessResult.NONE;
        }

        classNode.access |= Opcodes.ACC_PUBLIC;
        
        for (FieldNode field : classNode.fields) {
            if ((field.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) == 0) {
                field.access |= Opcodes.ACC_PUBLIC;
            }
        }

        for (MethodNode method : classNode.methods) {
            if ((method.access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) == 0) {
                method.access |= Opcodes.ACC_PUBLIC;
            }
        }
        
        return ProcessResult.PASSTHROUGH_TRANSFORMED;
    }

}
