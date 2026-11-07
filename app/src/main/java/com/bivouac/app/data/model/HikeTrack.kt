package com.bivouac.app.data.model

/**
 * Une trace : son nom, ses points et, pour un parcours créé dans Bivouac (RIC-23), ses points
 * d'appui.
 *
 * [anchors] est contrôlé ici, à la construction, quelle que soit sa provenance (fichier GPX ou
 * brouillon de création) : des points d'appui qui ne respectent pas les invariants de
 * [RouteAnchor.validOrNull] ne sont pas gardés et la trace devient une trace ordinaire (anchors
 * null), sans exception. C'est pourquoi ce n'est plus une data class : une data class garderait la
 * valeur passée telle quelle. Égalité, hachage, texte et [copy] restent ceux qu'elle aurait.
 */
class HikeTrack(
    val name: String?,
    val points: List<TrackPoint>,
    anchors: List<RouteAnchor>? = null,
) {
    val anchors: List<RouteAnchor>? = RouteAnchor.validOrNull(anchors, points.size)

    fun copy(
        name: String? = this.name,
        points: List<TrackPoint> = this.points,
        anchors: List<RouteAnchor>? = this.anchors,
    ): HikeTrack = HikeTrack(name, points, anchors)

    override fun equals(other: Any?): Boolean =
        other is HikeTrack && name == other.name && points == other.points && anchors == other.anchors

    override fun hashCode(): Int = (name.hashCode() * 31 + points.hashCode()) * 31 + anchors.hashCode()

    override fun toString(): String = "HikeTrack(name=$name, points=$points, anchors=$anchors)"
}
