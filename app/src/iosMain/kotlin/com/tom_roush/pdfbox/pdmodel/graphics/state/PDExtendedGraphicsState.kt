package com.tom_roush.pdfbox.pdmodel.graphics.state

import com.tom_roush.pdfbox.pdmodel.graphics.blend.BlendMode

class PDExtendedGraphicsState {
    var blendMode: BlendMode? = null
    var nonStrokingAlphaConstant: Float? = null
    var strokingAlphaConstant: Float? = null
}
