package androidx.annotation

import kotlin.reflect.KClass

/** androidx.annotation-experimental n'existe qu'en AAR : même annotation, sans effet. */
@Retention(AnnotationRetention.SOURCE)
@Target(AnnotationTarget.CLASS, AnnotationTarget.PROPERTY, AnnotationTarget.LOCAL_VARIABLE, AnnotationTarget.VALUE_PARAMETER,
    AnnotationTarget.CONSTRUCTOR, AnnotationTarget.FUNCTION, AnnotationTarget.PROPERTY_GETTER, AnnotationTarget.PROPERTY_SETTER,
    AnnotationTarget.FILE, AnnotationTarget.TYPEALIAS)
annotation class OptIn(vararg val markerClass: KClass<out Annotation>)
