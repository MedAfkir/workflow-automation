package com.afkir.workflow.plugin.meta;

import java.lang.annotation.*;


@Documented
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface Plugin {

    
    String id();

    
    String version();

    /** The name readers see for the plugin, such as "HTTP request". */
    String title() default "";
    
    /** What the plugin does, in plain sentences; code goes between backticks. */
    String description() default "";

    
    PluginType type() default PluginType.AUTO;

    
    String[] categories() default {};

    
    boolean deprecated() default false;

    
    String replacedBy() default "";

    /** Complete Workflows that use the plugin, in YAML. */
    Example[] examples() default {};

    /**
     * The record whose components, documented with {@link PropertyDoc}, describe a Flowable task's outputs.
     * Only a Flowable task sets it: a Runnable task's outputs are its {@code RunnableTask} output type, and a
     * trigger has none.
     */
    Class<?> outputs() default Void.class;
}