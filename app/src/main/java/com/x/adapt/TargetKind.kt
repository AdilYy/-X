package com.x.adapt

/** 目标的种类，决定定位器用哪种反射方式取。 */
enum class TargetKind {
    CLASS,
    METHOD,
    FIELD,
    CONSTRUCTOR
}
