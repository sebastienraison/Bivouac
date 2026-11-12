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
 *
 * [elevationEstimated] (RIC-23, lot F2) : les altitudes de la trace viennent, en tout ou en partie, du
 * modèle de terrain Copernicus GLO-30. Marqueur invisible : il ne s'affiche nulle part ; il sert à
 * l'export (mention de licence dans le GPX) et, plus tard, au Journal.
 *
 * [difficultPassages] (RIC-258, lot R1a) : les passages de cote SAC 4 ou plus des tronçons calculés par
 * BRouter, indices dans [points]. Contrôlés à la construction comme [anchors] ([DifficultPassage.validated]) :
 * un passage invalide est écarté seul, sans exception et sans toucher aux points d'appui.
 */
class HikeTrack(
    val name: String?,
    val points: List<TrackPoint>,
    anchors: List<RouteAnchor>? = null,
    val elevationEstimated: Boolean = false,
    difficultPassages: List<DifficultPassage> = emptyList(),
) {
    val anchors: List<RouteAnchor>? = RouteAnchor.validOrNull(anchors, points.size)
    val difficultPassages: List<DifficultPassage> = DifficultPassage.validated(difficultPassages, points.size)

    fun copy(
        name: String? = this.name,
        points: List<TrackPoint> = this.points,
        anchors: List<RouteAnchor>? = this.anchors,
        elevationEstimated: Boolean = this.elevationEstimated,
        difficultPassages: List<DifficultPassage> = this.difficultPassages,
    ): HikeTrack = HikeTrack(name, points, anchors, elevationEstimated, difficultPassages)

    override fun equals(other: Any?): Boolean =
        other is HikeTrack && name == other.name && points == other.points && anchors == other.anchors &&
            elevationEstimated == other.elevationEstimated && difficultPassages == other.difficultPassages

    override fun hashCode(): Int =
        (((name.hashCode() * 31 + points.hashCode()) * 31 + anchors.hashCode()) * 31 + elevationEstimated.hashCode()) * 31 +
            difficultPassages.hashCode()

    override fun toString(): String =
        "HikeTrack(name=$name, points=$points, anchors=$anchors, elevationEstimated=$elevationEstimated, " +
            "difficultPassages=$difficultPassages)"
}
