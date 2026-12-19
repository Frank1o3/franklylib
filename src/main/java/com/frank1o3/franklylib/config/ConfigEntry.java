package com.frank1o3.franklylib.config;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a field, record component, or getter/setter pair as part of a
 * {@link FranklyConfigHolder}'s persisted schema.
 *
 * <p>
 * Applies to three access styles, auto-detected by {@link ConfigSchema}:
 * <ul>
 * <li>A public, non-final field — read/written directly.</li>
 * <li>A private field with a matching getter (e.g. {@code size()} or
 * {@code getSize()}) and setter ({@code setSize(...)}) — invoked via
 * reflection.</li>
 * <li>A record component — records are immutable, so changes go through
 * {@link FranklyConfigHolder#update}, which rebuilds the record via its
 * canonical constructor.</li>
 * </ul>
 *
 * <p>
 * {@code id()} is the JSON key used on disk; if left blank the member's own
 * name is used. Renaming a field later without breaking old save files is
 * done with {@link ConfigAlias}, not by keeping the old {@code id()} forever.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ ElementType.FIELD, ElementType.METHOD, ElementType.RECORD_COMPONENT })
public @interface ConfigEntry {
    /** JSON key on disk. Defaults to the annotated member's name. */
    String id() default "";

    /** Optional human-readable description, surfaced to tools like a Mod Menu screen. */
    String comment() default "";

    /** Translation key for the entry's display name; defaults to its JSON id. */
    String displayName() default "";

    /** Translation key for a longer description. */
    String description() default "";

    /** Optional category and subcategory used to group generated controls. */
    String category() default "";

    String subcategory() default "";

    /** Sort order within the category; lower values appear first. */
    int order() default 0;

    /** Preferred widget-provider id, or empty to select by type. */
    String widget() default "";

    /** Translation key for a tooltip. */
    String tooltip() default "";

    /** Optional display unit, such as "blocks" or "%". */
    String unit() default "";

    /** Whether changing this value requires a restart to take effect. */
    boolean restartRequired() default false;

    /** Whether generated editors should display this entry without editing it. */
    boolean readOnly() default false;

    /**
     * Whether this entry may be included in an explicitly requested
     * server-to-client configuration snapshot. Disabled by default.
     */
    boolean sync() default false;
}
