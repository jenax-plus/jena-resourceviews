package org.aksw.jenax.reprogen.core;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

import org.aksw.jena.resourceviews.util.collections.IterableUtils;
import org.aksw.jena.resourceviews.util.DefaultPrefixes;
import org.aksw.jena.resourceviews.collections.proxy.TypeDecider;
import org.aksw.jena.resourceviews.collections.proxy.TypeDeciderImpl;
import org.aksw.jena.resourceviews.collections.model.RDFNodeMapperImpl;
import org.aksw.jenax.annotation.reprogen.Iri;
import org.aksw.jenax.annotation.reprogen.IriNs;
import org.aksw.jenax.annotation.reprogen.ResourceView;
import org.aksw.jena.resourceviews.util.ImplementationLazy;
import org.aksw.jena.resourceviews.util.SimpleImplementation;
import org.aksw.jenax.reprogen.util.ImplementationProxy;
import org.apache.jena.enhanced.BuiltinPersonalities;
import org.apache.jena.enhanced.EnhGraph;
import org.apache.jena.enhanced.EnhNode;
import org.apache.jena.enhanced.Implementation;
import org.apache.jena.enhanced.Personality;
import org.apache.jena.graph.Node;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.impl.ResourceImpl;
import org.apache.jena.shared.PrefixMapping;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.util.ResourceUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.reflect.ClassPath;
import com.google.common.reflect.ClassPath.ClassInfo;

public class JenaPluginUtils {

    private static final Logger logger = LoggerFactory.getLogger(JenaPluginUtils.class);

    static {
        JenaSystem.init();
    }

    /**
     * The type decider can
     * <ul>
     * 	 <li>decide for a given RDFNode whether a certain class can act as a view for it</li>
     *   <li>for a given view write out those triples to an RDFNode such that the type decider
     *   will consider the original view as applicable</li>
     * </ul>
     *
     * If you get an exception on typeDecider such as java.lang.NullPointerException
     * ensure to call JenaSystem.init() before calling methods on this class
     */
    protected static TypeDeciderImpl typeDecider;

    public static <T extends RDFNode> T polymorphicCast(RDFNode rdfNode, Class<T> viewClass, TypeDecider typeDecider) {
        T result = RDFNodeMapperImpl.castRdfNode(rdfNode, viewClass, typeDecider, false, false);
        return result;
    }

    /**
     * Cast an RDFNode to a given view w.r.t. types registered in the global TypeDecider
     *
     * @param <T>
     * @param rdfNode
     * @param viewClass
     * @return
     */
    public static <T extends RDFNode> T polymorphicCast(RDFNode rdfNode, Class<T> viewClass) {
        TypeDecider typeDecider = getTypeDecider();
        T result = RDFNodeMapperImpl.castRdfNode(rdfNode, viewClass, typeDecider, false, false);
        return result;
    }

    /**
     * Cast an RDFNode to a given view w.r.t. types registered in the global TypeDecider
     *
     * @param <T>
     * @param rdfNode
     * @return
     */
    public static <T extends RDFNode> T polymorphicCast(RDFNode rdfNode) {
        TypeDecider typeDecider = getTypeDecider();
        Collection<Class<?>> candidateClasses = typeDecider.getApplicableTypes(rdfNode.asResource());

        Class<?> clz = IterableUtils.expectOneItem(candidateClasses);
        @SuppressWarnings("unchecked")
        T result = polymorphicCast(rdfNode, (Class<T>)clz, typeDecider);

        return result;
    }

    public static <T extends RDFNode> T inModel(T rdfNode, Class<T> viewClass, Model target) {
        RDFNode r = rdfNode.inModel(target);
        T result = polymorphicCast(r, viewClass);
        return result;
    }

    /**
     * Copy all triples of the given rdf node into the target model and return
     * the result of a polymorphic cast
     *
     * @param <T>
     * @param rdfNode
     * @param viewClass
     * @param target
     * @return
     */
    public static <T extends Resource> T copyInto(T rdfNode, Class<T> viewClass, Model target) {
        Model m = rdfNode.getModel();
        target.add(m);
        T result = inModel(rdfNode, viewClass, target);
        return result;
    }

    /**
     * Copy only the triples of the closure of the given rdf node into the target model and return
     * the result of a polymorphic cast
     *
     * @param <T>
     * @param rdfNode
     * @param viewClass
     * @param target
     * @return
     */
    public static <T extends RDFNode> T copyClosureInto(T rdfNode, Class<T> viewClass, Model target) {
        if(rdfNode.isResource()) {
            Resource r = rdfNode.asResource();
            Model closure = ResourceUtils.reachableClosure(r);
            target.add(closure);
        }

        T result = inModel(rdfNode, viewClass, target);
        return result;
    }

    public static <T extends RDFNode> T reachableClosure(T rdfNode, Class<T> viewClass) {
        Model target;
        if(rdfNode.isResource()) {
            Resource r = rdfNode.asResource();
            target = ResourceUtils.reachableClosure(r);
        } else {
            target = ModelFactory.createDefaultModel();
        }

        T result = inModel(rdfNode, viewClass, target);
        return result;
    }

//	public static <T extends Resource> T copyClosure(T rdfNode, Class<T> viewClass) {
//		Model m = ResourceUtils.reachableClosure(rdfNode);
//		T result = inModel(rdfNode, viewClass, m);
//		return result;
//	}

    public static TypeDecider getTypeDecider() {
        if(typeDecider == null) {
            synchronized(JenaPluginUtils.class) {
                if (typeDecider == null) {
                    typeDecider = new TypeDeciderImpl();
                }
            }
        }
        return typeDecider;
    }

    public static void scan(Class<?> prototypeClass) {
        String basePackage = prototypeClass.getPackage().getName();
        scan(basePackage, BuiltinPersonalities.model);
    }

    public static void scan(String basePackage) {
        scan(basePackage, BuiltinPersonalities.model);
    }

    public static void scan(String basePackage, Personality<RDFNode> p) {
        scan(basePackage, p, DefaultPrefixes.get());
    }

    public static void scan(String basePackage, Personality<RDFNode> p, PrefixMapping pm) {
        Set<ClassInfo> classInfos;
//        System.err.println("Scanning " + basePackage);
        try {
            classInfos = ClassPath.from(Thread.currentThread().getContextClassLoader()).getTopLevelClassesRecursive(basePackage);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        for(ClassInfo classInfo : classInfos) {
            Class<?> clazz = classInfo.load();

            registerResourceClass(true, clazz, p, () -> pm);
        }

        // Build-time generated implementations (jena-resourceviews-codegen) are not found by package scanning -
        // they arrive via META-INF/resourceviews.index entries on the classpath. No-op when none are present.
        registerGeneratedResourceViews(p);
    }

    @SafeVarargs
    public static void registerResourceClasses(Class<? extends Resource> ... classes) {
        registerResourceClasses(true, classes);
    }

    public static void registerResourceClasses(Iterable<Class<?>> classes) {
        registerResourceClasses(true, classes);
    }

    @SafeVarargs
    public static void registerResourceClasses(Personality<RDFNode> personality, Class<? extends Resource> ... classes) {
        registerResourceClasses(personality, true, Arrays.asList(classes));
    }

    public static void registerResourceClasses(Personality<RDFNode> personality, Iterable<Class<?>> classes) {
        registerResourceClasses(personality, true, classes);
    }

    @SafeVarargs
    public static void registerResourceClasses(boolean lazy, Class<? extends Resource> ... classes) {
        registerResourceClasses(BuiltinPersonalities.model, lazy, Arrays.asList(classes));
    }

    public static void registerResourceClasses(boolean lazy, Iterable<Class<?>> classes) {
        registerResourceClasses(BuiltinPersonalities.model, lazy, classes);
    }

    @SafeVarargs
    public static void registerResourceClasses(Personality<RDFNode> personality, boolean lazy, Class<? extends Resource> ... classes) {
        registerResourceClasses(personality, lazy, Arrays.asList(classes));
    }

    public static void registerResourceClasses(Personality<RDFNode> personality, boolean lazy, Iterable<Class<?>> classes) {
        for(Class<?> clazz : classes) {
            registerResourceClass(lazy, clazz, personality, () -> DefaultPrefixes.get());
        }
    }

    public static void registerResourceClass(Class<? extends Resource> inter, Class<?> impl) {
        Personality<RDFNode> p = BuiltinPersonalities.model;

        if(Resource.class.isAssignableFrom(impl)) {
            boolean supportsProxying = supportsProxying(impl);
            if(supportsProxying) {
                @SuppressWarnings("unchecked")
                Class<? extends Resource> cls = (Class<? extends Resource>)impl;
                p.add(inter, createImplementation(cls, DefaultPrefixes.get()));
            }
        }
    }

    public static Implementation createDirectImplementation(Class<?> clazz) {
        Implementation result;
        if (!Modifier.isAbstract(clazz.getModifiers())) {
            try {
                Constructor<?> ctor = clazz.getConstructor(Node.class, EnhGraph.class);
                result = new SimpleImplementation((n, g) -> {
                    try {
                        return (EnhNode)ctor.newInstance(n, g);
                    } catch (InstantiationException | IllegalAccessException | IllegalArgumentException | InvocationTargetException e) {
                        throw new RuntimeException(e);
                    }
                });
            } catch (NoSuchMethodException e) {
                throw new RuntimeException("Resource implementation must provide the constructor (Node, EnhGraph)", e);
            } catch (SecurityException e) {
                throw new RuntimeException(e);
            }
        } else {
            throw new RuntimeException("Cannot register an abstract non-proxy class: " + clazz);
        }
        return result;
    }

    /**
     * Classpath resource written at build time by jena-resourceviews-maven-plugin (backed by
     * jena-resourceviews-codegen): one line per generated view implementation, holding the space-separated JVM
     * binary names {@code <viewClass> <implClass> [additionalRegistrationTypes...]}. Keep in sync with the plugin's
     * {@code GenerateResourceViewsMojo.INDEX_FILE_NAME} and codegen's {@code GenerationResult.indexLines()}.
     */
    public static final String GENERATED_INDEX_RESOURCE = "META-INF/resourceviews.index";

    /** Guards against registering the same generated implementation twice (scan may run repeatedly). */
    private static final Set<String> registeredGeneratedImpls = ConcurrentHashMap.newKeySet();

    /**
     * Registers all resource view implementations that were generated at build time and described by
     * {@code META-INF/resourceviews.index} entries on the classpath - plain Java classes extending ResourceImpl,
     * no ByteBuddy involvement. Each index entry binds its implementation under the view interface (plus any
     * further registration types that are super types of it), mirroring registerResourceClass's rules; the type
     * decider learns about the view class exactly as createProxyImplementation does.
     *
     * <p>Called automatically at the end of {@link #scan(String, Personality, PrefixMapping)} and safe to call
     * repeatedly - every implementation is registered at most once per JVM. Entries whose classes cannot be loaded
     * are skipped with a warning (such views can still be registered through scanning).</p>
     */
    public static void registerGeneratedResourceViews() {
        registerGeneratedResourceViews(BuiltinPersonalities.model);
    }

    public static void registerGeneratedResourceViews(Personality<RDFNode> personality) {
        ClassLoader classLoader = Thread.currentThread().getContextClassLoader();
        if(classLoader == null) {
            classLoader = JenaPluginUtils.class.getClassLoader();
        }

        java.util.Enumeration<java.net.URL> indexUrls;
        try {
            indexUrls = classLoader.getResources(GENERATED_INDEX_RESOURCE);
        } catch(IOException e) {
            logger.warn("Cannot enumerate " + GENERATED_INDEX_RESOURCE, e);
            return;
        }

        while(indexUrls.hasMoreElements()) {
            java.net.URL indexUrl = indexUrls.nextElement();
            for(String line : readIndexLines(indexUrl)) {
                registerGeneratedResourceViewLine(personality, classLoader, line);
            }
        }
    }

    private static List<String> readIndexLines(java.net.URL indexUrl) {
        List<String> result = new ArrayList<>();
        try(var reader = new java.io.BufferedReader(new java.io.InputStreamReader(indexUrl.openStream(), java.nio.charset.StandardCharsets.UTF_8))) {
            String line;
            while((line = reader.readLine()) != null) {
                line = line.trim();
                if(!line.isEmpty() && !line.startsWith("#")) {
                    result.add(line);
                }
            }
        } catch(IOException e) {
            logger.warn("Cannot read " + indexUrl, e);
        }
        return result;
    }

    private static void registerGeneratedResourceViewLine(Personality<RDFNode> personality, ClassLoader classLoader, String line) {
        String[] parts = line.split("\\s+");
        if(parts.length < 2) {
            logger.warn("Skipping malformed " + GENERATED_INDEX_RESOURCE + " entry: " + line);
            return;
        }
        String viewName = parts[0];
        String implName = parts[1];

        if(!registeredGeneratedImpls.add(implName)) {
            return; // already registered (repeated scan calls)
        }

        try {
            Class<?> viewClass = Class.forName(viewName, false, classLoader);
            Class<?> implClass = Class.forName(implName, false, classLoader);

            if(!Resource.class.isAssignableFrom(viewClass)) {
                logger.warn("Generated resource view entry skipped - " + viewName + " is not a Resource");
                return;
            }
            if(!Resource.class.isAssignableFrom(implClass)) {
                logger.warn("Generated implementation skipped - " + implName + " does not extend Resource");
                return;
            }

            // Mirror createProxyImplementation: the type decider must know the view class for polymorphic dispatch.
            ((TypeDeciderImpl)getTypeDecider()).registerClasses(viewClass);

            Implementation direct = createDirectImplementation(implClass);
            Class<?> finalViewClass = viewClass;
            Implementation impl = new SimpleImplementation((n, g) -> {
                // Mirror the proxy path's factory wrapper: materialize rdf:type triples so polymorphic resolution
                // sees them exactly as it would for a proxied view.
                Resource tmp = new ResourceImpl(n, g);
                getTypeDecider().writeTypeTriples(tmp, finalViewClass);
                return direct.wrap(n, g);
            });

            @SuppressWarnings("unchecked")
            Class<? extends Resource> cls = (Class<? extends Resource>)viewClass;
            personality.add(cls, impl);

            // Additional registration types from the index (@ResourceView(value=...)): same super-type rule as
            // registerResourceClass - anything that is not a super type of the view is rejected with a warning.
            for(int i = 2; i < parts.length; ++i) {
                Class<?> additionalType = Class.forName(parts[i], false, classLoader);
                if(additionalType.isAssignableFrom(viewClass)) {
                    @SuppressWarnings("unchecked")
                    Class<? extends Resource> addCls = (Class<? extends Resource>)additionalType;
                    personality.add(addCls, impl);
                } else {
                    logger.warn("Not a super type: Cannot register generated implementation for " + viewClass + " with specified type " + additionalType);
                }
            }

            if(logger.isDebugEnabled()) {
                logger.debug("Registered generated resource view implementation " + implName + " for " + viewName);
            }
        } catch(ClassNotFoundException | LinkageError e) {
            registeredGeneratedImpls.remove(implName); // allow a later attempt once the class becomes available
            logger.warn("Skipping generated resource view entry (class not loadable): " + line + " (" + e + ")");
        }
    }

    public static Implementation createProxyImplementation(boolean lazy, Class<?> clazz, Supplier<PrefixMapping> pm) {
        Implementation result;

        TypeDecider typeDecider = getTypeDecider();
        ((TypeDeciderImpl)typeDecider).registerClasses(clazz);

        if (lazy) {
            // We don't clone the prefixes anymore for performance reasons

            // Better clone the prefix mapping as the provided may have changed
            // by the time we actually perform the init
            // PrefixMapping clone = new PrefixMappingImpl();
            // clone.setNsPrefixes(pm);
            result = new ImplementationLazy(() -> createImplementation(clazz, pm.get()), clazz);
        } else {
            result = createImplementation(clazz, pm.get());
        }

        return result;
    }

    public static Implementation createImplementation(Class<?> clazz, PrefixMapping pm) {
        @SuppressWarnings("unchecked")
        Class<? extends Resource> cls = (Class<? extends Resource>)clazz;

        TypeDecider typeDecider = getTypeDecider();

        if (logger.isDebugEnabled()) {
            logger.debug("Creating implementation for " + clazz);
        }

        BiFunction<Node, EnhGraph, ? extends Resource> proxyFactory =
                MapperProxyUtils.createProxyFactory(cls, pm, typeDecider);


        BiFunction<Node, EnhGraph, ? extends Resource> proxyFactory2 = (n, m) -> {
            Resource tmp = new ResourceImpl(n, m);
            typeDecider.writeTypeTriples(tmp, cls);

            Resource r = proxyFactory.apply(n, m);
            return r;
        };

        Implementation result = new ImplementationProxy(proxyFactory2);
        return result;
    }

//    public static void registerResourceClass(Class<?> clazz, Personality<RDFNode> p, PrefixMapping pm) {
//        registerResourceClass(clazz, p, pm, false);
//    }

    public static void registerResourceClass(boolean lazy, Class<?> clazz, Personality<RDFNode> p, Supplier<PrefixMapping> pm) {
        if (Resource.class.isAssignableFrom(clazz)) {
            ResourceView resourceView = clazz.getAnnotation(ResourceView.class);
            Class<?>[] rawSuperTypes = resourceView == null
                    ? null
                    : resourceView.value();

            // If ResourceView is used without arguments then use the annotated type itself
            Class<?>[] superTypes = rawSuperTypes == null || rawSuperTypes.length == 0
                    ? new Class<?>[] {clazz}
                    : rawSuperTypes;

            List<Class<?>> effectiveTypes = new ArrayList<>(Arrays.asList(superTypes));
            //effectiveTypes.add(clazz);

            boolean needsProxying = Modifier.isAbstract(clazz.getModifiers()) || supportsProxying(clazz);
            Implementation impl = needsProxying
                    ? createProxyImplementation(lazy, clazz, pm)
                    : createDirectImplementation(clazz);

            for(Class<?> type : effectiveTypes) {
                if(!type.isAssignableFrom(clazz)) {
                    if (logger.isWarnEnabled()) {
                        logger.warn("Not a super type: Cannot register implementation for " + clazz + " with specified type " + type);
                    }
                } else {
                    @SuppressWarnings("unchecked")
                    Class<? extends Resource> cls = (Class<? extends Resource>)type;

                    if (logger.isDebugEnabled()) {
                        logger.debug("Registering ResourceView from " + clazz);
                    }
                    p.add(cls, impl);
                }
            }
        }
    }

    /**
     * Returns true if any method is annotated with {@link Iri} or {@link IriNs}.
     *
     * @param clazz
     * @return
     */
    public static boolean supportsProxying(Class<?> clazz) {
        boolean result = false;
        //int mods = clazz.getModifiers();
        //if(Modifier.isInterface(mods) || !Modifier.isAbstract(mods)) {
            // Check if the class is annotated by @ResourceView
            result = clazz.getAnnotation(ResourceView.class) != null;

            if (!result) {
                // Check if there ary any @Iri annotations
                for (Method m : clazz.getDeclaredMethods()) {
                    try {
                        Iri[] iris = m.getAnnotationsByType(Iri.class);
                        result = iris.length > 0;
                        if (!result) {
                            IriNs[] iriNss = m.getAnnotationsByType(IriNs.class);
                            result = iriNss.length > 0;
                        }

                        if (result) {
                            break;
                        }
                    } catch (Exception e) {
                        e.addSuppressed(new RuntimeException("Error processing method " + m));
                        throw e;
                    }
                }
            }
        //}

        return result;
    }


    /**
     * Utility method for easing implementations of 'getOrSet' default methods on resource views.
     *
     * Example usage:
     * <pre>
     * {@code
     * class QualifiedDerivation {
     *   @Iri(ProvTerms.hadActivity)
     *   Activity getHadActivity();
     *   QualifiedDerivation setHadActivity(Resource activity);
     *
     *   default Activity getOrSetHadActivity() {
     *     return JenaPluginUtils.getOrSet(this, Activity.class, this::getHadActivity, this::setHadActivity);
     *   }
     * }
     * }
     * </pre>
     *
     * @param <I>
     * @param <O>
     * @param in
     * @param clz
     * @param getter
     * @param setter
     * @return
     */
    public static <I extends RDFNode, O extends RDFNode> O getOrSet(
            I in, Class<O> clz, Supplier<? extends O> getter, Function<? super O, ?> setter) {
        O result = getter.get();
        if (result == null) {
            result = in.getModel().createResource().as(clz);
            setter.apply(result);
        }
        return result;
    }

    public static <I extends RDFNode, O extends RDFNode, C extends Collection<O>>
    O addNew(I in, Class<O> clz, Function<? super I, C> getCollection) {
        return addNewCore(in, clz, () -> getCollection.apply(in), Collection::add);
    }

    public static <I extends RDFNode, X extends RDFNode, C> X addNewCore(
            I in, Class<X> clz, Supplier<C> getter, BiFunction<C, X, ?> adder) {
        C collection = getter.get();
        X item = in.getModel().createResource().as(clz);
        adder.apply(collection, item);

        return item;
    }
}
