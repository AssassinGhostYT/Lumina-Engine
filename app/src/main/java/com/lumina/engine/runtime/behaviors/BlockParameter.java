package com.lumina.engine.runtime.behaviors;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Describes a parameter slot for a @BlockAnnotation block. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface BlockParameter {
    /** Parameter name shown in the block UI. */
    String name();
    /** Parameter kind: "text", "num", "bool". */
    String kind() default "text";
    /** Default value shown in the block. */
    String defaultValue() default "";
    /** Human-readable description. */
    String description() default "";
}
