package com.afkir.workflow.app.plugin;

import com.afkir.workflow.app.plugin.PluginDescriptor.PluginKind;
import com.afkir.workflow.engine.plugin.PluginRegistry;
import com.afkir.workflow.engine.trigger.TriggerPluginRegistry;
import com.afkir.workflow.plugin.meta.Plugin;
import com.afkir.workflow.plugin.task.FlowableTask;
import com.afkir.workflow.plugin.task.RunnableTask;
import com.afkir.workflow.plugin.trigger.PolledTrigger;
import com.afkir.workflow.plugin.trigger.WebhookTrigger;
import tools.jackson.core.type.TypeReference;
import tools.jackson.core.util.DefaultIndenter;
import tools.jackson.core.util.DefaultPrettyPrinter;
import tools.jackson.core.util.Separators;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.ParameterizedType;
import java.net.JarURLConnection;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.jar.JarFile;
import java.util.stream.Stream;

/**
 * Writes the plugin catalog the manual generates its Reference chapters from, with neither Spring nor a database:
 * {@code PluginCatalogExport <output file> <repository root> <commit> <source root>...}. It finds every
 * {@link Plugin} class under {@code com.afkir.workflow} on the classpath, registers it as the application does,
 * and writes the catalog in the format docs/plugin-catalog.md describes, the same bytes for the same plugins.
 */
public final class PluginCatalogExport {

    static final int FORMAT_VERSION = 1;

    static final String REPOSITORY = "MedAfkir/workflow-automation";

    private static final String SCANNED_PACKAGE = "com.afkir.workflow";

    private final Path repositoryRoot;
    private final List<Path> sourceRoots;
    private final PluginSchemaBuilder schemas = new PluginSchemaBuilder();

    PluginCatalogExport(Path repositoryRoot, List<Path> sourceRoots) {
        this.repositoryRoot = repositoryRoot.toAbsolutePath().normalize();
        this.sourceRoots = sourceRoots.stream().map(root -> root.toAbsolutePath().normalize()).toList();
    }

    public static void main(String[] args) throws IOException {
        if (args.length < 4) {
            throw new IllegalArgumentException(
                    "Usage: PluginCatalogExport <output file> <repository root> <commit> <source root>...");
        }
        var output = Path.of(args[0]);
        var sourceRoots = Arrays.stream(args, 3, args.length).map(Path::of).toList();
        var catalog = new PluginCatalogExport(Path.of(args[1]), sourceRoots).catalog(discoverPlugins(), args[2]);
        Files.createDirectories(output.toAbsolutePath().getParent());
        Files.writeString(output, toJson(catalog));
    }

    /** One instance of every class annotated with {@link Plugin} under {@code com.afkir.workflow}. */
    static List<Object> discoverPlugins() {
        var loader = PluginCatalogExport.class.getClassLoader();
        var plugins = new ArrayList<>();
        for (var name : classNames(loader)) {
            Class<?> type;
            try {
                type = Class.forName(name, false, loader);
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Cannot load " + name, e);
            }
            if (type.isAnnotationPresent(Plugin.class)) {
                plugins.add(instantiate(type));
            }
        }
        return plugins;
    }

    Catalog catalog(List<Object> plugins, String commit) {
        var notAPlugin = plugins.stream()
                .filter(plugin -> !(plugin instanceof RunnableTask<?, ?> || plugin instanceof FlowableTask<?>
                        || plugin instanceof PolledTrigger<?> || plugin instanceof WebhookTrigger<?>))
                .map(plugin -> plugin.getClass().getName())
                .toList();
        if (!notAPlugin.isEmpty()) {
            throw new IllegalStateException("Annotated with @Plugin but neither a task nor a trigger: " + notAPlugin);
        }
        var tasks = new PluginRegistry(instancesOf(plugins, RunnableTask.class), instancesOf(plugins, FlowableTask.class));
        var triggers = new TriggerPluginRegistry(
                instancesOf(plugins, PolledTrigger.class), instancesOf(plugins, WebhookTrigger.class));

        var entries = Stream.of(
                        tasks.all().values().stream().map(this::taskEntry),
                        triggers.polled().values().stream()
                                .map(p -> triggerEntry(p.meta(), p.instance().getClass(), p.configType())),
                        triggers.webhooks().values().stream()
                                .map(p -> triggerEntry(p.meta(), p.instance().getClass(), p.configType())))
                .flatMap(stream -> stream)
                .sorted(Comparator.comparing(Entry::id))
                .toList();
        return new Catalog(FORMAT_VERSION, new Source(REPOSITORY, commit.isBlank() ? null : commit), entries);
    }

    static String toJson(Catalog catalog) {
        var mapper = JsonMapper.builder().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
        // As maps, every object of the catalog, records included, is written with its keys sorted.
        Map<String, Object> tree = mapper.convertValue(catalog, new TypeReference<>() {});
        var lineBreak = new DefaultIndenter("  ", "\n");
        var printer = new DefaultPrettyPrinter(Separators.createDefaultInstance()
                .withObjectNameValueSpacing(Separators.Spacing.AFTER)
                .withObjectEmptySeparator("")
                .withArrayEmptySeparator(""))
                .withObjectIndenter(lineBreak)
                .withArrayIndenter(lineBreak);
        return mapper.writer().with(printer).writeValueAsString(tree) + "\n";
    }

    private Entry taskEntry(PluginRegistry.RegisteredPlugin plugin) {
        var meta = plugin.meta();
        var type = plugin.instance().getClass();
        return switch (plugin.kind()) {
            case RUNNABLE -> {
                requireNoDeclaredOutputs(meta, type);
                yield entry(meta, PluginKind.RUNNABLE, type, plugin.inputType(), typeArgument(type, RunnableTask.class, 1));
            }
            case FLOWABLE -> entry(meta, PluginKind.FLOWABLE, type, plugin.inputType(),
                    meta.outputs() == Void.class ? null : meta.outputs());
        };
    }

    private Entry triggerEntry(Plugin meta, Class<?> type, Class<?> configType) {
        requireNoDeclaredOutputs(meta, type);
        return entry(meta, PluginKind.TRIGGER, type, configType, null);
    }

    private Entry entry(Plugin meta, PluginKind kind, Class<?> type, Class<?> inputType, Class<?> outputType) {
        return new Entry(
                meta.id(),
                kind,
                meta.title().isBlank() ? null : meta.title(),
                meta.description().isBlank() ? null : meta.description(),
                meta.caution().isBlank() ? null : meta.caution(),
                List.of(meta.categories()),
                meta.version(),
                meta.deprecated(),
                meta.replacedBy().isBlank() ? null : meta.replacedBy(),
                sourcePath(type),
                schemas.buildSchema(inputType),
                outputType == null ? null : schemas.buildSchema(outputType),
                Arrays.stream(meta.examples()).map(example -> new CatalogExample(example.title(), example.code())).toList());
    }

    private String sourcePath(Class<?> type) {
        var topLevel = type;
        while (topLevel.getEnclosingClass() != null) {
            topLevel = topLevel.getEnclosingClass();
        }
        var relative = topLevel.getName().replace('.', '/') + ".java";
        var found = sourceRoots.stream().map(root -> root.resolve(relative)).filter(Files::isRegularFile).toList();
        if (found.size() != 1) {
            throw new IllegalStateException(
                    "Expected one source file for " + type.getName() + " under " + sourceRoots + ", found " + found);
        }
        return repositoryRoot.relativize(found.getFirst()).toString().replace(File.separatorChar, '/');
    }

    private static void requireNoDeclaredOutputs(Plugin meta, Class<?> type) {
        if (meta.outputs() != Void.class) {
            throw new IllegalStateException(type.getName() + " declares @Plugin outputs, which only a Flowable task does");
        }
    }

    private static Class<?> typeArgument(Class<?> type, Class<?> generic, int index) {
        for (var implemented : type.getGenericInterfaces()) {
            if (implemented instanceof ParameterizedType parameterized && parameterized.getRawType() == generic
                    && parameterized.getActualTypeArguments()[index] instanceof Class<?> argument) {
                return argument;
            }
        }
        throw new IllegalStateException("Cannot resolve the outputs of " + type.getName());
    }

    @SuppressWarnings("unchecked")
    private static <T> List<T> instancesOf(List<Object> plugins, Class<?> kind) {
        return plugins.stream().filter(kind::isInstance).map(plugin -> (T) plugin).toList();
    }

    private static Object instantiate(Class<?> type) {
        try {
            return type.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot create " + type.getName() + " without arguments", e);
        }
    }

    private static SortedSet<String> classNames(ClassLoader loader) {
        var packagePath = SCANNED_PACKAGE.replace('.', '/');
        var names = new TreeSet<String>();
        try {
            for (URL url : Collections.list(loader.getResources(packagePath))) {
                switch (url.getProtocol()) {
                    case "file" -> {
                        var directory = Path.of(url.toURI());
                        try (var files = Files.walk(directory)) {
                            files.map(file -> directory.relativize(file).toString().replace(File.separatorChar, '/'))
                                    .forEach(file -> addClassName(names, packagePath + "/" + file));
                        }
                    }
                    case "jar" -> {
                        var jarPath = Path.of(((JarURLConnection) url.openConnection()).getJarFileURL().toURI());
                        try (var jar = new JarFile(jarPath.toFile())) {
                            jar.stream()
                                    .filter(entry -> entry.getName().startsWith(packagePath + "/"))
                                    .forEach(entry -> addClassName(names, entry.getName()));
                        }
                    }
                    default -> throw new IllegalStateException("Cannot list the classes in " + url);
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
        return names;
    }

    private static void addClassName(SortedSet<String> names, String path) {
        if (path.endsWith(".class") && !path.endsWith("-info.class")) {
            names.add(path.substring(0, path.length() - ".class".length()).replace('/', '.'));
        }
    }

    record Catalog(int formatVersion, Source source, List<Entry> plugins) {
    }

    record Source(String repository, String commit) {
    }

    record Entry(
            String id,
            PluginKind kind,
            String title,
            String description,
            String caution,
            List<String> categories,
            String version,
            boolean deprecated,
            String replacedBy,
            String sourcePath,
            Map<String, Object> inputs,
            Map<String, Object> outputs,
            List<CatalogExample> examples) {
    }

    record CatalogExample(String title, String code) {
    }
}
