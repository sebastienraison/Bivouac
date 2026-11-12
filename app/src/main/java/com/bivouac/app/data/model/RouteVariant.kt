package com.bivouac.app.data.model

/**
 * RIC-258 (RIC-23, lot R1a) : l'itinéraire choisi pour un tronçon calculé par BRouter. Dans l'app, en
 * français : Classique, Préférer le balisé, Éviter les routes, Plus court. [CLASSIC] est le réglage
 * par défaut du profil : c'est aussi ce que vaut tout tronçon dont le fichier ne dit rien.
 */
enum class RouteVariant { CLASSIC, MARKED, AVOID_ROADS, SHORTEST }
