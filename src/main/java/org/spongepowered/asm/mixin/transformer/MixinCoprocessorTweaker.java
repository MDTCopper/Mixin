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

import java.util.List;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.service.IMixinScope;
import org.spongepowered.asm.service.MixinScope;
import org.spongepowered.asm.tweaker.AccessConfig;
import org.spongepowered.asm.tweaker.ClassTweaker;

/**
 * Coprocessor that applies {@link ClassTweaker} access wideners and interface injections
 * declared by active {@link MixinConfig}s matching the current {@link IMixinScope}.
 */
class MixinCoprocessorTweaker extends MixinCoprocessor {

    private final List<MixinConfig> configs;

    MixinCoprocessorTweaker(List<MixinConfig> configs) {
        this.configs = configs;
    }

    @Override
    String getName() {
        return "tweaker";
    }

    @Override
    ProcessResult process(String className, ClassNode classNode) {
        IMixinScope currentScope = MixinScope.get();
        boolean modified = false;
        for (MixinConfig config : this.configs) {
            if (config.matchesScope(currentScope)) {
                AccessConfig accessConfig = config.getActiveAccessConfig();
                if (accessConfig != null && !accessConfig.isEmpty()) {
                    modified |= ClassTweaker.transformClassNode(classNode, accessConfig);
                }
            }
        }
        return modified ? ProcessResult.TRANSFORMED : ProcessResult.NONE;
    }

}
