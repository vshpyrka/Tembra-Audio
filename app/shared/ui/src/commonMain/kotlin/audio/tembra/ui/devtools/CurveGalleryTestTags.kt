package audio.tembra.ui.devtools

import audio.tembra.core.effects.EffectType

/** The test tags of the curve gallery (feature 013, contracts/curve-toolkit.md §C): its root, its plots, its handles, its sliders and its readouts. */
internal object CurveGalleryTestTags {
    const val ROOT = "devtools.curveGallery"

    /** The free curve's plot, the line that says what a touch found, the line that counts the straight pieces and the tolerance slider. */
    const val FREE_PLOT = "$ROOT.free"
    const val FREE_NEAREST = "$ROOT.free.nearest"
    const val FREE_PIECES = "$ROOT.free.pieces"
    const val FREE_TOLERANCE = "$ROOT.free.tolerance"

    /** The handle of the free curve's point [index], handles included, from 0. */
    fun point(index: Int): String = "$ROOT.free.point.$index"

    /** The picture of the effect [type] and the slider under it. */
    fun shape(type: EffectType): String = "$ROOT.shape.${type.wire}"

    fun shapeSlider(type: EffectType): String = "$ROOT.shape.${type.wire}.slider"

    /** The glide's plot and its progress slider. */
    const val GLIDE_PLOT = "$ROOT.glide"
    const val GLIDE_PROGRESS = "$ROOT.glide.progress"

    /** The thinning's plot (feature 015), the line that counts the kept points and the tolerance slider. */
    const val THIN_PLOT = "$ROOT.thin"
    const val THIN_KEPT = "$ROOT.thin.kept"
    const val THIN_TOLERANCE = "$ROOT.thin.tolerance"

    /** The bend's plot (feature 015), its handle and the line that says whether the stretch is whole or where it is cut. */
    const val BEND_PLOT = "$ROOT.bend"
    const val BEND_HANDLE = "$ROOT.bend.handle"
    const val BEND_CUT = "$ROOT.bend.cut"
}
