package com.lumina.engine.runtime.behaviors;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/** Marks a class as a visual block node in the Lumina editor. */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface BlockAnnotation {
    /** Human-readable title displayed in the editor. */
    String title();
    /** Localized label shown in the UI. */
    String label() default "";
    /** Description shown in the (i) info button. */
    String desc() default "";
    /** Category groups the block (e.g. "UI", "Graphics", "Characters"). */
    String category() default "";
    /** Return type of the block: "void", "bool", "num", "text". */
    String ret() default "void";
    /** Parameters for the block. */
    BlockParameter[] params() default {};
}
