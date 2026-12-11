package com.afkir.workflow.plugin.meta;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** One of {@link Plugin#examples()}: a complete Workflow, in YAML, that a reader can publish as it is. */
@Documented
@Target({})
@Retention(RetentionPolicy.RUNTIME)
public @interface Example {

    String title();

    String code();
}
