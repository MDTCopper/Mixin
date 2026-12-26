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

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

import org.spongepowered.asm.logging.Level;
import org.spongepowered.asm.logging.ILogger;
import org.spongepowered.asm.launch.MixinInitialisationError;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.MixinEnvironment.CompatibilityLevel;
import org.spongepowered.asm.mixin.MixinEnvironment.Option;
import org.spongepowered.asm.mixin.Overwrite;
import org.spongepowered.asm.mixin.extensibility.IEnvironmentTokenProvider;
import org.spongepowered.asm.mixin.extensibility.IMixinConfig;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigSource;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.InjectionPoint;
import org.spongepowered.asm.mixin.injection.selectors.ITargetSelectorDynamic;
import org.spongepowered.asm.mixin.injection.selectors.TargetSelector;
import org.spongepowered.asm.mixin.refmap.IReferenceMapper;
import org.spongepowered.asm.mixin.transformer.ext.Extensions;
import org.spongepowered.asm.mixin.transformer.throwables.InvalidMixinException;
import org.spongepowered.asm.service.IMixinScope;
import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.service.MixinService;
import org.spongepowered.asm.tweaker.AccessConfig;
import org.spongepowered.asm.tweaker.ClassTweaker;

import org.spongepowered.asm.util.Strings;
import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.annotations.SerializedName;

/**
 * Mixin configuration bundle
 */
final class MixinConfig implements Comparable<MixinConfig>, IMixinConfig {
    
    /**
     * Wrapper for injection options
     */
    static class InjectorOptions {
        
        /**
         * Specifies the default value for <tt>require</tt> to be used when no
         * explicit value is defined on the injector. Setting this value to 1
         * essentially makes all injectors in the config automatically required.
         * Individual injectors can still be marked optional by explicitly
         * setting their <tt>require</tt> value to 0. 
         */
        @SerializedName("defaultRequire")
        int defaultRequireValue = 0;
        
        /**
         * Specifies the name for injector groups which have no explicit group
         * name defined. It is recommended to set this value when grouping
         * injectors to support global injector groupings in the future.
         */
        @SerializedName("defaultGroup")
        String defaultGroup = "default";
        
        /**
         * The namespace for custom injection points and dynamic selectors
         */
        @SerializedName("namespace")
        String namespace;
        
        /**
         * List of fully-qualified custom injection point classes to register
         */
        @SerializedName("injectionPoints")
        List<String> injectionPoints;
        
        /**
         * List of fully-qualified dynamic selector classes to register
         */
        @SerializedName("dynamicSelectors")
        List<String> dynamicSelectors;
        
        /**
         * Allows the max Shift.By value to adjusted from the environment
         * default, max value is 5
         */
        @SerializedName("maxShiftBy")
        int maxShiftBy = InjectionPoint.DEFAULT_ALLOWED_SHIFT_BY;

        void mergeFrom(InjectorOptions parent) {
            if (this.defaultRequireValue == 0) {
                this.defaultRequireValue = parent.defaultRequireValue;
            }
            if ("default".equals(this.defaultGroup)) {
                this.defaultGroup = parent.defaultGroup;
            }
            if (this.maxShiftBy == InjectionPoint.DEFAULT_ALLOWED_SHIFT_BY) {
                this.maxShiftBy = parent.maxShiftBy;
            }
        }
        
    }
    
    /**
     * Wrapper for overwrite options
     */
    static class OverwriteOptions {
        
        /**
         * Flag which specifies whether an overwrite with lower visibility than
         * its target is allowed to be applied, the visibility will be upgraded
         * if the target method is nonprivate but the merged method is private.
         */
        @SerializedName("conformVisibility")
        boolean conformAccessModifiers;
        
        /**
         * Changes the default always-overwrite behaviour of mixins to
         * explicitly require {@link Overwrite} annotations on overwrite methods
         */
        @SerializedName("requireAnnotations")
        boolean requireOverwriteAnnotations;
        
        void mergeFrom(OverwriteOptions parent) {
            this.conformAccessModifiers |= parent.conformAccessModifiers;
            this.requireOverwriteAnnotations |= parent.requireOverwriteAnnotations;
        }
        
    }
    
    /**
     * Callback listener for certain mixin init steps
     */
    interface IListener {

        /**
         * Called when a mixin has been successfully prepared
         * 
         * @param mixin mixin which was prepared
         */
        public abstract void onPrepare(MixinInfo mixin);

        /**
         * Called when a mixin has completed post-initialisation
         * 
         * @param mixin mixin which completed postinit
         */
        public abstract void onInit(MixinInfo mixin);

    }
    
    /**
     * Global order of mixin configs, used to determine ordering between configs
     * with equivalent priority
     */
    private static int configOrder = 0;

    /**
     * Global list of mixin classes, so we can skip any duplicates
     */
    private static final Set<ScopeKey> globalMixinList = Collections.synchronizedSet(new HashSet<ScopeKey>());
    
    /**
     * Log even more things
     */
    private final ILogger logger = MixinService.getService().getLogger("mixin");
    
    /**
     * Map of mixin target classes to mixin infos
     */
    private final transient Map<String, List<MixinInfo>> mixinMapping = new HashMap<String, List<MixinInfo>>();
    
    /**
     * Targets for this configuration which haven't been mixed yet 
     */
    private final transient Set<String> unhandledTargets = new HashSet<String>();
    
    /**
     * Mixins which have been parsed but not yet prepared 
     */
    private final transient List<MixinInfo> pendingMixins = new ArrayList<MixinInfo>();
    
    /**
     * All mixins loaded by this config 
     */
    private final transient List<MixinInfo> mixins = new ArrayList<MixinInfo>();
    
    /**
     * Marshal 
     */
    private transient Config handle;

    /**
     * Opaque target container scope this config applies to (null = unscoped/all)
     */
    private transient IMixinScope targetScope;

    /**
     * Wrapper for optional {@code options.mixin} configuration settings
     */
    static class MixinOptions {

        @SerializedName("required")
        Boolean requiredValue;

        @SerializedName("configPriority")
        int configPriority = IMixinConfig.DEFAULT_PRIORITY;

        @SerializedName("mixinPriority")
        int mixinPriority = IMixinConfig.DEFAULT_PRIORITY;

        @SerializedName("plugin")
        String pluginClassName;

        @SerializedName("injectors")
        InjectorOptions injectorOptions;

        @SerializedName("overwrites")
        OverwriteOptions overwriteOptions;

        @SerializedName("tokenProviders")
        List<String> tokenProviders;

    }

    /**
     * Wrapper for optional per-section {@code options} configuration settings
     */
    static class Options {

        @SerializedName("mixin")
        MixinOptions mixinOptions;

        /**
         * Reserved for future access transformer options; unknown keys are
         * ignored safely.
         */
        @SerializedName("access")
        JsonObject accessOptions;

    }

    /**
     * Actual value of required, defaulting to {@code true} unless overridden
     * by {@code options.mixin.required} or {@link Option#IGNORE_REQUIRED}.
     */
    private transient boolean required = true;

    /**
     * Configuration priority
     */
    private transient int priority = IMixinConfig.DEFAULT_PRIORITY;

    /**
     * Default mixin priority
     */
    private transient int mixinPriority = IMixinConfig.DEFAULT_PRIORITY;

    /**
     * Package containing all mixins. This package will be monitored by the
     * transformer so that we can explode if some dummy tries to reference a
     * mixin class directly.
     */
    @SerializedName("package")
    private String mixinPackage;

    /**
     * Raw {@code mixins} JSON element: either a flat array (treated as
     * {@code common}) or an object keyed by side name.
     */
    @SerializedName("mixins")
    private JsonElement mixinsElement;

    /**
     * Parsed mixin classes grouped by lowercased side name ({@code common} is
     * always active).
     */
    private transient Map<String, List<String>> mixinClassesBySide = new LinkedHashMap<String, List<String>>();

    /**
     * Optional {@code access} JSON section ({@code accessible},
     * {@code extendable}, {@code mutable}).
     */
    @SerializedName("access")
    private JsonObject accessElement;

    /**
     * Optional {@code options} JSON section.
     */
    @SerializedName("options")
    private Options options;

    /**
     * Parsed full {@link AccessConfig} for all sides declared in this config.
     */
    private transient AccessConfig accessConfig = AccessConfig.EMPTY;

    /**
     * {@link AccessConfig} filtered to the active sides for the current environment.
     */
    private transient AccessConfig activeAccessConfig = AccessConfig.EMPTY;

    /**
     * Intrinsic order (for sorting configurations with identical priority)
     */
    private final transient int order = MixinConfig.configOrder++;

    private final transient List<IListener> listeners = new ArrayList<IListener>();

    private transient IMixinService service;

    /**
     * Parent environment 
     */
    private transient MixinEnvironment env;

    /**
     * Name of the file this config was initialised from
     */
    private transient String name;

    /**
     * The source of this mixin config
     */
    private transient IMixinConfigSource source;

    /**
     * Name of the {@link IMixinConfigPlugin} to hook onto this MixinConfig 
     */
    private transient String pluginClassName;

    /**
     * Injector options 
     */
    private transient InjectorOptions injectorOptions;

    /**
     * Overwrite options 
     */
    private transient OverwriteOptions overwriteOptions;

    /**
     * Names of {@link IEnvironmentTokenProvider} classes declared in options.mixin.tokenProviders
     */
    private transient List<String> tokenProviderClassNames;

    /**
     * Config plugin, if supplied
     */
    private transient PluginHandle plugin;

    /**
     * Keep track of initialisation state 
     */
    private transient boolean initialised = false;

    /**
     * Keep track of initialisation state 
     */
    private transient boolean prepared = false;
    
    /**
     * Track whether this mixin has been evaluated for selection yet 
     */
    private transient boolean visited = false;
    
    /**
     * Compatibility level read from the config (or default if none specified)
     */
    private transient CompatibilityLevel compatibilityLevel = CompatibilityLevel.DEFAULT;
    
    /**
     * Only emit the compatibility level warning for any increase in the class
     * version, track warned level here 
     */
    private transient int warnedClassVersion = 0;

    /**
     * Service decorations on this config
     */
    private transient Map<String, Object> decorations;

    /**
     * Spawn via GSON, no public ctor for you 
     */
    private MixinConfig() {}
    
    /**
     * Called immediately after deserialisation
     * 
     * @param name Mixin config name
     * @param fallbackEnvironment Fallback environment if not specified in
     *      config
     * @return true if the config was successfully initialised and should be
     *      returned, or false if initialisation failed and the config should
     *      be discarded
     */
    private boolean onLoad(IMixinService service, String name, MixinEnvironment fallbackEnvironment, IMixinConfigSource source) {
        this.service = service;
        this.name = name;
        this.source = source;
        this.env = fallbackEnvironment != null ? fallbackEnvironment : MixinEnvironment.getDefaultEnvironment();

        Options opts = this.options != null ? this.options : new Options();
        MixinOptions mixinOpts = opts.mixinOptions != null ? opts.mixinOptions : new MixinOptions();
        boolean req = mixinOpts.requiredValue != null ? mixinOpts.requiredValue.booleanValue() : true;
        this.required = req && !this.env.getOption(Option.IGNORE_REQUIRED);
        this.priority = mixinOpts.configPriority >= 0 ? mixinOpts.configPriority : IMixinConfig.DEFAULT_PRIORITY;
        this.mixinPriority = mixinOpts.mixinPriority >= 0 ? mixinOpts.mixinPriority : IMixinConfig.DEFAULT_PRIORITY;
        this.pluginClassName = mixinOpts.pluginClassName;
        this.injectorOptions = mixinOpts.injectorOptions != null ? mixinOpts.injectorOptions : new InjectorOptions();
        this.overwriteOptions = mixinOpts.overwriteOptions != null ? mixinOpts.overwriteOptions : new OverwriteOptions();
        this.tokenProviderClassNames = mixinOpts.tokenProviders;

        this.mixinClassesBySide = MixinConfig.parseMixinsBySide(this.mixinsElement);
        this.accessConfig = ClassTweaker.parseSections(this.accessElement, null, null);

        return this.postInit();
    }

    private static Map<String, List<String>> parseMixinsBySide(JsonElement element) {
        Map<String, List<String>> bySide = new LinkedHashMap<String, List<String>>();
        if (element == null || element.isJsonNull()) {
            return bySide;
        }
        if (element.isJsonArray()) {
            List<String> list = MixinConfig.readStringArray(element.getAsJsonArray());
            if (!list.isEmpty()) {
                bySide.put(AccessConfig.SIDE_COMMON, list);
            }
        } else if (element.isJsonObject()) {
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                JsonElement val = entry.getValue();
                if (val != null && val.isJsonArray()) {
                    List<String> list = MixinConfig.readStringArray(val.getAsJsonArray());
                    if (!list.isEmpty()) {
                        bySide.put(entry.getKey().toLowerCase(Locale.ROOT), list);
                    }
                }
            }
        }
        return bySide;
    }

    private static List<String> readStringArray(JsonArray array) {
        List<String> list = new ArrayList<String>();
        for (JsonElement item : array) {
            if (item != null && item.isJsonPrimitive()) {
                list.add(item.getAsString());
            }
        }
        return list;
    }

    private boolean postInit() throws MixinInitialisationError {
        if (this.initialised) {
            throw new MixinInitialisationError("Mixin config " + this.name + " was already initialised.");
        }

        this.initialised = true;
        this.compatibilityLevel = MixinEnvironment.getCompatibilityLevel();
        this.initExtensions();
        return true;
    }

    /**
     * Called by MixinTargetContext when class version is elevated, allows us to
     * warn devs (or end-users with verbose turned on, for whatever reason) that
     * the current compatibility level is too low for the classes being
     * processed. The warning is only emitted at WARN for each new class version
     * and at DEBUG thereafter.
     *
     * <p>The logic here is that we only really care about supported class
     * features, but a version of mixin which doesn't actually support newer
     * features may well be able to operate with classes *compiled* with a newer
     * JDK, but we don't actually know that for sure).</p>
     */
    void checkCompatibilityLevel(MixinInfo mixin, int majorVersion, int minorVersion) {
        if (majorVersion <= this.compatibilityLevel.getClassMajorVersion()) {
            return;
        }

        Level logLevel = this.isVerboseLogging() && majorVersion > this.warnedClassVersion ? Level.WARN : Level.DEBUG;
        String message = majorVersion > CompatibilityLevel.MAX_SUPPORTED.getClassMajorVersion()
                ? "the current version of Mixin" : "the declared compatibility level";
        this.warnedClassVersion = majorVersion;
        this.logger.log(logLevel, "{}: Class version {} required is higher than the class version supported by {} ({} supports class version {})",
                mixin, majorVersion, message, this.compatibilityLevel, this.compatibilityLevel.getClassMajorVersion());
    }

    private void initExtensions() {
        if (this.injectorOptions.injectionPoints != null) {
            for (String injectionPointClassName : this.injectorOptions.injectionPoints) {
                this.initInjectionPoint(injectionPointClassName, this.injectorOptions.namespace);
            }
        }

        if (this.injectorOptions.dynamicSelectors != null) {
            for (String dynamicSelectorClassName : this.injectorOptions.dynamicSelectors) {
                this.initDynamicSelector(dynamicSelectorClassName, this.injectorOptions.namespace);
            }
        }

        if (this.tokenProviderClassNames != null) {
            String namespace = this.source != null ? this.source.getId() : null;
            for (String tokenProviderClassName : this.tokenProviderClassNames) {
                this.initTokenProvider(tokenProviderClassName, namespace);
            }
        }
    }

    private void initTokenProvider(String className, String namespace) {
        try {
            Class<?> providerClass = this.findExtensionClass(className, IEnvironmentTokenProvider.class, "token provider");
            if (providerClass != null) {
                IEnvironmentTokenProvider provider = (IEnvironmentTokenProvider)providerClass.getDeclaredConstructor().newInstance();
                this.env.registerTokenProvider(namespace, provider);
            }
        } catch (Throwable th) {
            this.logger.catching(th);
        }
    }

    @SuppressWarnings("unchecked")
    private void initInjectionPoint(String className, String namespace) {
        try {
            Class<?> injectionPointClass = this.findExtensionClass(className, InjectionPoint.class, "injection point");
            if (injectionPointClass != null) {
                try {
                    injectionPointClass.getMethod("find", String.class, InsnList.class, Collection.class);
                } catch (NoSuchMethodException cnfe) {
                    this.logger.error("Unable to register injection point {} for {}, the class is not compatible with this version of Mixin",
                            className, this, cnfe);
                    return;
                }

                InjectionPoint.register((Class<? extends InjectionPoint>)injectionPointClass, namespace);
            }
        } catch (Throwable th) {
            this.logger.catching(th);
        }
    }

    @SuppressWarnings("unchecked")
    private void initDynamicSelector(String className, String namespace) {
        try {
            Class<?> dynamicSelectorClass = this.findExtensionClass(className, ITargetSelectorDynamic.class, "dynamic selector");
            if (dynamicSelectorClass != null) {
                TargetSelector.register((Class<? extends ITargetSelectorDynamic>)dynamicSelectorClass, namespace);
            }
        } catch (Throwable th) {
            this.logger.catching(th);
        }
    }

    private Class<?> findExtensionClass(String className, Class<?> superType, String extensionType) {
        Class<?> extensionClass = null;
        try {
            extensionClass = this.service.getClassProvider().findPluginClass(className, this.targetScope, true);
        } catch (ClassNotFoundException cnfe) {
            this.logger.error("Unable to register {} {} for {}, the specified class was not found", extensionType, className, this, cnfe);
            return null;
        }

        if (!superType.isAssignableFrom(extensionClass)) {
            this.logger.error("Unable to register {} {} for {}, class is not assignable to {}", extensionType, className, this, superType);
            return null;
        }
        return extensionClass;
    }

    /**
     * Add a new listener
     *
     * @param listener listener to add
     */
    void addListener(IListener listener) {
        this.listeners.add(listener);
    }

    /**
     * Initialise the config once it's selected
     */
    void onSelect() {
        this.plugin = new PluginHandle(this, this.service, this.pluginClassName);
        this.plugin.onLoad(Strings.nullToEmpty(this.mixinPackage));

        if (!Strings.isNullOrEmpty(this.mixinPackage) && !this.mixinPackage.endsWith(".")) {
            this.mixinPackage += ".";
        }
    }

    /**
     * <p>Initialisation routine. It's important that we call this routine as
     * late as possible. In general we want to call it on the first call to
     * transform() in the parent transformer. At the very least we want to be
     * called <em>after</em> all the transformers for the current environment
     * have been spawned, because we will run the mixin bytecode through the
     * transformer chain and naturally we want this to happen at a point when we
     * can be reasonably sure that all transfomers have loaded.</p>
     *
     * <p>For this reason we will invoke the initialisation on the first call to
     * either the <em>hasMixinsFor()</em> or <em>getMixinsFor()</em> methods.
     * </p>
     */
    void prepare(Extensions extensions) {
        if (this.prepared) {
            return;
        }
        this.prepared = true;

        Set<String> activeSides = this.service.getActiveSides();
        this.activeAccessConfig = this.accessConfig.forSides(activeSides);

        for (Map.Entry<String, List<String>> entry : this.mixinClassesBySide.entrySet()) {
            String side = entry.getKey();
            if (AccessConfig.isSideActive(side, activeSides)) {
                this.prepareMixins(side, entry.getValue(), false, extensions);
            }
        }
    }
    
    void postInitialise(Extensions extensions) {
        if (this.plugin != null) {
            List<String> pluginMixins = this.plugin.getMixins();
            this.prepareMixins("companion plugin", pluginMixins, true, extensions);
        }
        
        for (Iterator<MixinInfo> iter = this.mixins.iterator(); iter.hasNext();) {
            MixinInfo mixin = iter.next();
            try {
                mixin.validate();
                for (IListener listener : this.listeners) {
                    listener.onInit(mixin);
                }
            } catch (InvalidMixinException ex) {
                this.logger.error(ex.getMixin() + ": " + ex.getMessage(), ex);
                this.removeMixin(mixin);
                iter.remove();
            } catch (Exception ex) {
                this.logger.error(ex.getMessage(), ex);
                this.removeMixin(mixin);
                iter.remove();
            }
        }
    }

    private void removeMixin(MixinInfo remove) {
        for (List<MixinInfo> mixinsFor : this.mixinMapping.values()) {
            for (Iterator<MixinInfo> iter = mixinsFor.iterator(); iter.hasNext();) {
                if (remove == iter.next()) {
                    iter.remove();
                }
            }
        }
    }

    private void prepareMixins(String collectionName, List<String> mixinClasses, boolean ignorePlugin, Extensions extensions) {
        if (mixinClasses == null) {
            return;
        }
        
        if (Strings.isNullOrEmpty(this.mixinPackage)) {
            if (mixinClasses.size() > 0) {
                this.logger.error("{} declares mixin classes in {} but does not specify a package, {} orphaned mixins will not be loaded: {}",
                        this, collectionName, mixinClasses.size(), mixinClasses);
            }
            return;
        }
        
        for (String mixinClass : mixinClasses) {
            String fqMixinClass = this.mixinPackage + mixinClass;
            
            ScopeKey mixinKey = new ScopeKey(this.targetScope, fqMixinClass);
            if (mixinClass == null || MixinConfig.globalMixinList.contains(mixinKey)) {
                continue;
            }
            
            MixinInfo mixin = null;
            
            try {
                this.pendingMixins.add(mixin = new MixinInfo(this.service, this, mixinClass, this.plugin, ignorePlugin, extensions));
                MixinConfig.globalMixinList.add(mixinKey);
            } catch (InvalidMixinException ex) {
                if (this.required) {
                    throw ex;
                }
                this.logger.error(ex.getMessage(), ex);
            } catch (Exception ex) {
                if (this.required) {
                    throw new InvalidMixinException(mixin, "Error initialising mixin " + mixin + " - " + ex.getClass() + ": " + ex.getMessage(), ex);
                }
                this.logger.error(ex.getMessage(), ex);
            }
        }
        
        for (MixinInfo mixin : this.pendingMixins) {
            try {
                mixin.parseTargets();
                if (mixin.getTargetClasses().size() > 0) {
                    for (String targetClass : mixin.getTargetClasses()) {
                        String targetClassName = targetClass.replace('/', '.');
                        this.mixinsFor(targetClassName).add(mixin);
                        this.unhandledTargets.add(targetClassName);
                    }
                    for (IListener listener : this.listeners) {
                        listener.onPrepare(mixin);
                    }
                    this.mixins.add(mixin);
                }
            } catch (InvalidMixinException ex) {
                if (this.required) {
                    throw ex;
                }
                this.logger.error(ex.getMessage(), ex);
            } catch (Exception ex) {
                if (this.required) {
                    throw new InvalidMixinException(mixin, "Error initialising mixin " + mixin + " - " + ex.getClass() + ": " + ex.getMessage(), ex);
                }
                this.logger.error(ex.getMessage(), ex);
            }
        }
        
        this.pendingMixins.clear();
    }

    void postApply(String transformedName, ClassNode targetClass) {
        this.unhandledTargets.remove(transformedName);
    }
    
    /**
     * Get the target container scope this config is bound to.
     *
     * @return target scope handle, or {@code null} if unscoped
     */
    IMixinScope getTargetScope() {
        return this.targetScope;
    }

    /**
     * Bind this config to a target container scope.
     *
     * @param targetScope target scope handle, or {@code null} if unscoped
     */
    void setTargetScope(IMixinScope targetScope) {
        this.targetScope = targetScope;
    }

    /**
     * Check whether this config applies to the given scope.
     *
     * @param scope active scope handle
     * @return true if this config is unscoped or matches {@code scope}
     */
    boolean matchesScope(IMixinScope scope) {
        return this.targetScope == null || Objects.equals(this.targetScope, scope);
    }

    /**
     * Get marshalling handle
     */
    public Config getHandle() {
        if (this.handle == null) {
            this.handle = new Config(this);
        }
        return this.handle;
    }
    
    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.transformer.IMixinConfig#isRequired()
     */
    @Override
    public boolean isRequired() {
        return this.required;
    }
    
    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.extensibility.IMixinConfig
     *      #getEnvironment()
     */
    @Override
    public MixinEnvironment getEnvironment() {
        return this.env;
    }
    
    MixinConfig getParent() {
        return null;
    }
    
    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.transformer.IMixinConfig#getName()
     */
    @Override
    public String getName() {
        return this.name;
    }
    
    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.extensibility.IMixinConfig#getSource()
     */
    @Override
    public IMixinConfigSource getSource() {
        return this.source;
    }
    
    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.extensibility.IMixinConfig
     *      #getCleanSourceId()
     */
    @Override
    public String getCleanSourceId() {
        if (this.source == null) {
            return null;
        }
        String sourceId = this.source.getId();
        if (sourceId == null) {
            return null;
        }
        return sourceId.replaceAll("[^A-Za-z]", "");
    }

    /**
     * Get the package containing all mixin classes
     */
    @Override
    public String getMixinPackage() {
        return Strings.nullToEmpty(this.mixinPackage);
    }
    
    /**
     * Get the priority
     */
    @Override
    public int getPriority() {
        return this.priority;
    }

    /**
     * Get the default priority for mixins in this config. Values specified in
     * the mixin annotation still override this value
     */
    public int getDefaultMixinPriority() {
        return this.mixinPriority;
    }
    
    /**
     * Get the defined value for the {@link Inject#require} parameter on
     * injectors defined in mixins in this configuration.
     * 
     * @return default require value
     */
    public int getDefaultRequiredInjections() {
        return this.injectorOptions.defaultRequireValue;
    }
    
    /**
     * Get the defined injector group for injectors
     * 
     * @return default group name
     */
    public String getDefaultInjectorGroup() {
        String defaultGroup = this.injectorOptions.defaultGroup;
        return defaultGroup != null && !defaultGroup.isEmpty() ? defaultGroup : "default";
    }
    
    /**
     * Get whether visibility level for overwritten methods should be conformed
     * to the target class
     * 
     * @return true if conform is enabled
     */
    public boolean conformOverwriteVisibility() {
        return this.overwriteOptions.conformAccessModifiers;
    }
    
    /**
     * Get whether {@link Overwrite} annotations are required to enable
     * overwrite behaviour for mixins in this config
     * 
     * @return true to require overwriting methods to be annotated
     */
    public boolean requireOverwriteAnnotations() {
        return this.overwriteOptions.requireOverwriteAnnotations;
    }
    
    /**
     * Get the maximum allowed value of {@link At#by}. High values of shift can
     * indicate very brittle injectors and in general should be replaced with
     * slices. This value determines the warning/error threshold (behaviour
     * determined by the environment) for the value of <tt>by</tt>.
     * 
     * @return defined shift warning threshold for this config
     */
    public int getMaxShiftByValue() {
        return Math.min(Math.max(this.injectorOptions.maxShiftBy, 0), InjectionPoint.MAX_ALLOWED_SHIFT_BY);
    }

    // AMS - temp
    public boolean select(MixinEnvironment environment) {
        this.visited = true;
        return this.env == environment;
    }
    
    // AMS - temp
    boolean isVisited() {
        return this.visited;
    }
    
    /**
     * Get the number of mixins in this config, for debug logging
     * 
     * @return total enumerated mixins in set
     */
    int getDeclaredMixinCount() {
        int total = 0;
        for (List<String> classes : this.mixinClassesBySide.values()) {
            if (classes != null) {
                total += classes.size();
            }
        }
        return total;
    }

    /**
     * Get the number of mixins actually initialised, for debug logging
     *
     * @return total enumerated mixins in set
     */
    int getMixinCount() {
        return this.mixins.size();
    }

    /**
     * Get the parsed {@link AccessConfig} for all sides declared in this config.
     *
     * @return access config (never {@code null})
     */
    AccessConfig getAccessConfig() {
        return this.accessConfig;
    }

    /**
     * Get the active-side filtered {@link AccessConfig} for this config.
     *
     * @return active access config (never {@code null})
     */
    AccessConfig getActiveAccessConfig() {
        return this.activeAccessConfig;
    }

    /**
     * Get the list of mixin classes we will be applying
     */
    public List<String> getClasses() {
        if (Strings.isNullOrEmpty(this.mixinPackage)) {
            return Collections.<String>emptyList();
        }

        List<String> list = new ArrayList<String>();
        for (List<String> classes : this.mixinClassesBySide.values()) {
            if (classes != null) {
                for (String className : classes) {
                    list.add(this.mixinPackage + className);
                }
            }
        }
        return Collections.unmodifiableList(list);
    }

    /**
     * Get whether to propagate the source file attribute from a mixin onto the
     * target class (legacy option removed; always returns {@code false}).
     */
    public boolean shouldSetSourceFile() {
        return false;
    }

    /**
     * Get the reference remapper for injectors (legacy refmaps removed; always
     * returns {@link IReferenceMapper#DEFAULT}).
     */
    public IReferenceMapper getReferenceMapper() {
        return IReferenceMapper.DEFAULT;
    }
    
    String remapClassName(String className, String reference) {
//        String remapped = this.plugin != null ? this.plugin.remap(className, reference) : null;
//        if (remapped != null) {
//            return remapped;
//        }
        return this.getReferenceMapper().remap(className, reference);
    }
    
    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.transformer.IMixinConfig#getPlugin()
     */
    @Override
    public IMixinConfigPlugin getPlugin() {
        return this.plugin.get();
    }
    
    /**
     * Returns a mutable view of the targets set, used to pass the targets to
     * config plugins 
     */
    public Set<String> getTargetsSet() {
        return this.mixinMapping.keySet();
    }

    /* (non-Javadoc)
     * @see org.spongepowered.asm.mixin.transformer.IMixinConfig#getTargets()
     */
    @Override
    public Set<String> getTargets() {
        return Collections.<String>unmodifiableSet(this.mixinMapping.keySet());
    }
    
    /**
     * Get targets for this configuration
     */
    public Set<String> getUnhandledTargets() {
        return Collections.<String>unmodifiableSet(this.unhandledTargets);
    }
    
    /**
     * Decorate this config with arbitrary metadata for debugging or
     * compatibility purposes
     * 
     * @param key meta key
     * @param value meta value
     * @param <V> value type
     * @throws IllegalArgumentException if the specified key exists already
     */
    @Override
    public <V> void decorate(String key, V value) {
        if (this.decorations == null) {
            this.decorations = new HashMap<String, Object>();
        }
        if (this.decorations.containsKey(key)) {
            throw new IllegalArgumentException(String.format("Decoration with key '%s' already exists on config %s", key, this));
        }
        this.decorations.put(key, value);
    }
    
    /**
     * Get whether this node is decorated with the specified key
     * 
     * @param key meta key
     * @return true if the specified decoration exists
     */
    @Override
    public boolean hasDecoration(String key) {
        return this.decorations != null && this.decorations.get(key) != null;
    }
    
    /**
     * Get the specified decoration
     * 
     * @param key meta key
     * @param <V> value type
     * @return decoration value or null if absent
     */
    @Override
    @SuppressWarnings("unchecked")
    public <V> V getDecoration(String key) {
        return (V) (this.decorations == null ? null : this.decorations.get(key));
    }

    /**
     * Get the logging level for this config
     */
    public Level getLoggingLevel() {
        return this.isVerboseLogging() ? Level.INFO : Level.DEBUG;
    }

    /**
     * Get whether verbose logging is enabled
     */
    public boolean isVerboseLogging() {
        return this.env != null && this.env.getOption(Option.DEBUG_VERBOSE);
    }

    /**
     * Get whether this config's package matches the supplied class name
     * 
     * @param className Class name to check
     * @return True if the specified class name is in this config's mixin
     *      package
     */
    public boolean packageMatch(String className) {
        return !Strings.isNullOrEmpty(this.mixinPackage) && className.startsWith(this.mixinPackage);
    }
    
    /**
     * Check whether this configuration bundle has a mixin for the specified
     * class
     * 
     * @param targetClass target class
     * @return true if this bundle contains any mixins for the specified target
     */
    public boolean hasMixinsFor(String targetClass) {
        return this.mixinMapping.containsKey(targetClass);
    }
    
    boolean hasPendingMixinsFor(String targetClass) {
        if (this.packageMatch(targetClass)) {
            return false;
        }
        for (MixinInfo pendingMixin : this.pendingMixins) {
            if (pendingMixin.hasDeclaredTarget(targetClass)) {
                return true;
            }
        }
        return false;
    }
    
    /**
     * Get mixins for the specified target class
     * 
     * @param targetClass target class
     * @return mixins for the specified target
     */
    public List<MixinInfo> getMixinsFor(String targetClass) {
        return this.mixinsFor(targetClass);
    }

    private List<MixinInfo> mixinsFor(String targetClass) {
        List<MixinInfo> mixins = this.mixinMapping.get(targetClass);
        if (mixins == null) {
            mixins = new ArrayList<MixinInfo>();
            this.mixinMapping.put(targetClass, mixins);
        }
        return mixins;
    }

    /**
     * Updates a mixin with new bytecode
     *
     * @param mixinClass Name of the mixin class
     * @param classNode New class
     * @return List of classes that need to be updated
     */
    public List<String> reloadMixin(String mixinClass, ClassNode classNode) {
        for (Iterator<MixinInfo> iter = this.mixins.iterator(); iter.hasNext();) {
            MixinInfo mixin = iter.next();
            if (mixin.getClassName().equals(mixinClass)) {
                mixin.reloadMixin(classNode);
                return mixin.getTargetClasses();
            }
        }
        return Collections.<String>emptyList();
    }
    
    @Override
    public String toString() {
        return this.name;
    }

    /* (non-Javadoc)
     * @see java.lang.Comparable#compareTo(java.lang.Object)
     */
    @Override
    public int compareTo(MixinConfig other) {
        if (other == null) {
            return 0;
        }
        if (other.priority == this.priority) {
            return this.order - other.order;
        }
        return (this.priority - other.priority);
    }
    
    /**
     * Factory method, creates a new mixin configuration bundle from the
     * specified configFile, which must be accessible on the classpath
     * 
     * @param configFile configuration file to load
     * @param outer fallback environment
     * @return new Config
     */
    static Config create(String configFile, MixinEnvironment outer, IMixinConfigSource source) {
        return MixinConfig.create(configFile, outer, source, null);
    }

    static Config create(String configFile, MixinEnvironment outer, IMixinConfigSource source, IMixinScope targetScope) {
        try {
            IMixinService service = MixinService.getService();
            InputStream resource = service.getResourceAsStream(configFile);
            if (resource == null) {
                throw new IllegalArgumentException(String.format("The specified resource '%s' was invalid or could not be read", configFile));
            }
            MixinConfig config = new Gson().fromJson(new InputStreamReader(resource, StandardCharsets.UTF_8), MixinConfig.class);
            config.setTargetScope(targetScope);
            if (config.onLoad(service, configFile, outer, source)) {
                return config.getHandle();
            }
            return null;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException(String.format("The specified resource '%s' was invalid or could not be read", configFile), ex);
        }
    }

    static Config createFromJson(String configName, String configJson, MixinEnvironment outer, IMixinConfigSource source, IMixinScope targetScope) {
        try {
            IMixinService service = MixinService.getService();
            if (configJson == null) {
                throw new IllegalArgumentException(String.format("The specified mixin config '%s' had null JSON content", configName));
            }
            MixinConfig config = new Gson().fromJson(new StringReader(configJson), MixinConfig.class);
            config.setTargetScope(targetScope);
            if (config.onLoad(service, configName, outer, source)) {
                return config.getHandle();
            }
            return null;
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalArgumentException(String.format("The specified mixin config '%s' was invalid or could not be read", configName), ex);
        }
    }

}
