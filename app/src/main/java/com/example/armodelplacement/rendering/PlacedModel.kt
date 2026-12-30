package com.example.armodelplacement.rendering

import com.google.ar.core.Anchor

/** A GLB model attached to a world anchor, with user-controlled yaw rotation. */
class PlacedModel(
    val anchor: Anchor,
    val model: GlbModel,
    var yawDeg: Float = 0f,
) {
    /** World-space half extents of the model bounding box (for shadow + collision). */
    val halfExtents = floatArrayOf(
        (model.boundsMax[0] - model.boundsMin[0]) / 2f,
        (model.boundsMax[1] - model.boundsMin[1]) / 2f,
        (model.boundsMax[2] - model.boundsMin[2]) / 2f,
    )

    val center = floatArrayOf(
        (model.boundsMax[0] + model.boundsMin[0]) / 2f,
        (model.boundsMax[1] + model.boundsMin[1]) / 2f,
        (model.boundsMax[2] + model.boundsMin[2]) / 2f,
    )

    /** Set when the spatial bounding box collides with the environment -> render red. */
    var colliding = false
}
