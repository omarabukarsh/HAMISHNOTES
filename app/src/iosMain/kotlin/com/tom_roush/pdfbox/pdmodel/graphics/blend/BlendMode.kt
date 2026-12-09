package com.tom_roush.pdfbox.pdmodel.graphics.blend

import platform.CoreGraphics.CGBlendMode

class BlendMode private constructor(internal val cg: CGBlendMode) {
    companion object {
        val NORMAL = BlendMode(CGBlendMode.kCGBlendModeNormal)
        val MULTIPLY = BlendMode(CGBlendMode.kCGBlendModeMultiply)
        val SCREEN = BlendMode(CGBlendMode.kCGBlendModeScreen)
        val DARKEN = BlendMode(CGBlendMode.kCGBlendModeDarken)
    }
}
