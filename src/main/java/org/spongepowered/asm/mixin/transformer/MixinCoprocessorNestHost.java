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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError;
import org.spongepowered.asm.service.MixinService;
import org.spongepowered.asm.util.LanguageFeatures;
import org.spongepowered.asm.util.asm.ClassNodeAdapter;

/**
 * Coprocessor which handles merging nest members into nest hosts.
 */
class MixinCoprocessorNestHost extends MixinCoprocessor {
    
    /**
     * Classes which are nest hosts with new members injected by mixins (keyed by scope + hostName)
     */
    private final Map<ScopeKey, Set<String>> nestHosts = new HashMap<ScopeKey, Set<String>>();

    MixinCoprocessorNestHost() {
    }
    
    void registerNestMember(String hostName, String memberName) {
        this.registerNestMember(null, hostName, memberName);
    }

    void registerNestMember(Object hostScope, String hostName, String memberName) {
        ScopeKey key = new ScopeKey(hostScope, hostName);
        Set<String> nestMembers = this.nestHosts.get(key);
        if (nestMembers == null) {
            this.nestHosts.put(key, nestMembers = new HashSet<String>());
        }
        nestMembers.add(memberName);
    }
    
    @Override
    String getName() {
        return "nesthost";
    }

    @Override
    boolean postProcess(String className, ClassNode classNode) {
        Object scope = MixinService.getService().getBytecodeProvider().getRootScope();
        Set<String> newMembers = this.nestHosts.get(new ScopeKey(scope, className));
        if (newMembers == null && scope != null) {
            newMembers = this.nestHosts.get(new ScopeKey(null, className));
        }
        if (newMembers == null) {
            return false;
        }
        
        if (!MixinEnvironment.getCompatibilityLevel().supports(LanguageFeatures.NESTING) || newMembers.isEmpty()) {
            return false;
        }
        
        String nestHost = ClassNodeAdapter.getNestHostClass(classNode);
        if (nestHost != null) {
            throw new MixinTransformerError(String.format("Nest host candidate %s is a nest member", classNode.name));
        }
        
        List<String> nestMembers = ClassNodeAdapter.getNestMembers(classNode);
        if (nestMembers == null) {
            nestMembers = new ArrayList<String>(newMembers);
        } else {
            LinkedHashSet<String> combinedMembers = new LinkedHashSet<String>(nestMembers);
            combinedMembers.addAll(newMembers);
            nestMembers.clear();
            nestMembers.addAll(combinedMembers);
        }
        ClassNodeAdapter.setNestMembers(classNode, nestMembers);
        return true;
    }

}
