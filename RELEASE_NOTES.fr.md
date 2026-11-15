# Bivouac : notes de version

*[English version](RELEASE_NOTES.md)*

## V2.8.0

**Créer un parcours sur la carte :**

- La Planification crée un parcours sans fichier GPX : chaque point posé sur la carte est relié
  au précédent en suivant les sentiers, avec la distance et le dénivelé au fur et à mesure
- Quatre itinéraires au choix pour chaque tronçon : Classique, Préférer le balisé, Éviter les
  routes, Plus court. Les itinéraires qui valent la peine s'affichent estompés sur la carte, avec
  ce qu'ils font gagner et ce qu'ils coûtent
- Les sentiers difficiles et très difficiles (cotés T4 et plus) sont signalés sur la carte, sur
  le profil et dans les Détails du parcours
- Un tronçon peut être tracé en ligne droite là où aucun sentier n'existe
- Un parcours enregistré se modifie ensuite : déplacer, ajouter ou retirer un point ; les
  bivouacs suivent le nouveau tracé, ou sont retirés s'ils en sont trop loin
- Les itinéraires sont calculés par BRouter, une application libre et gratuite à installer à
  part ; Bivouac guide son installation. Le calcul se fait sur l'appareil, sans connexion, une
  fois les données de la zone téléchargées dans BRouter

**Planification :**

- « Rendre la trace modifiable » recalcule une trace importée par les sentiers, pour la modifier
  comme un parcours créé ; la trace d'origine est conservée
- « Inverser le parcours » retourne le sens de marche, bivouacs en place
- Le profil d'altitude porte un curseur, reporté sur la carte
- Une trace sans altitude peut recevoir une altitude estimée par un modèle de terrain
  (Copernicus GLO-30, téléchargement à la demande, désactivable avec les services non libres)
- Un seul bouton « Charger ou créer un parcours » dans la banque
- La Planification n'affiche plus les heures d'une trace importée : un parcours prévoit un
  trajet, pas une sortie passée. Une rando dupliquée depuis le Journal perd ses heures

**Réglages :**

- Création de parcours : itinéraire par défaut, préférence pour le balisé, quantité
  d'itinéraires alternatifs
- Crédits : BRouter et Copernicus

## V2.7.2

**Application allégée :**

- Le code est désormais optimisé et réduit à la compilation : l'APK passe de 16,5 Mo à environ
  4 Mo

**Photos du Journal :**

- Une photo dont la position GPS est loin de la trace (plus de 500 m), mais prise à moins de
  deux minutes d'un point enregistré, est désormais placée d'après son heure et marquée
  approximative
- Les vignettes signalent les photos qui n'ont pas de position sur la trace
- Les badges des vignettes changent : position approximative, une épingle avec un point
  d'interrogation (au lieu du viseur) ; photo retirée de la carte, un œil barré (au lieu de
  l'épingle barrée, qui signale désormais une photo sans position)

**Journal :**

- Import de plusieurs fichiers : quand un fichier n'a pas d'heure, les jours sont rangés dans
  l'ordre naturel de leurs noms, « jour 2 » avant « jour 10 »
- Analyse : les étiquettes de durée de pauses proches s'empilent au lieu de se recouvrir

**Carte :**

- Le bouton de recentrage prend une icône de cadrage, pour ne plus être confondu avec la position

## V2.7.1

Version de correctifs, après les tests communautaires de F-Droid et la recette de la 2.7.0.

**Journal :**

- Une rando gardée en une seule journée qui passe minuit affiche ses deux dates, « 31 décembre et
  1er janvier » au lieu de la seule date de début
- Dans la liste, les randos affichées somment à leur année et les années au total, sans écart
  d'arrondi
- La vue « plusieurs traces sur la carte » ne passe plus sous la barre de navigation à trois
  boutons
- L'Analyse d'une trace sans horodatage ni altitude le dit en une phrase, au lieu d'annoncer la
  pente puis de la retirer
- Le Bilan se recalcule à chaque affichage : une rando ajoutée ou supprimée y apparaît sans
  redémarrer l'application

**Planification :**

- Les segments affichés somment exactement au total affiché
- Plus aucune tuile de carte chargée au démarrage sur l'écran vide

**Langue :**

- Les dates et les heures suivent la langue de l'application : sur un appareil réglé dans une
  autre langue que le français ou l'anglais, une phrase ne mélange plus deux langues
- Dialogue « Arrêt prolongé » : « 1er » pour le premier du mois, heures et durée écrites de la même
  façon, « 13h58 », « 19h02 »

## V2.7.0

**Trek de plusieurs jours dans un seul fichier GPX (nouveau) :**

- À l'import, Bivouac repère les arrêts prolongés de nuit (au moins quatre heures, entre 19 h et
  5 h à l'heure du lieu) et demande, pour chacun, bivouac ou simple pause
- Bivouac : la rando se lit jour par jour. Pause : elle reste une journée, l'arrêt compte en pause,
  pas en marche
- Les randos déjà présentes sont passées en revue au premier lancement ; « Détecter les bivouacs »,
  dans le menu d'une rando, permet d'y revenir

**Planification :**

- Un bivouac posé sur une trace à points espacés ne retire plus rien au total
- Le tiroir ne passe plus sous la barre de navigation à trois boutons

**Trace sans altitude :**

- Signalée dans le tiroir ; dénivelé, profil et pente marqués indisponibles au lieu de 0 m, durée
  estimée conservée comme ordre de grandeur, dénivelé non compté au Bilan

**Corrections :**

- Un import qui ne peut pas être enregistré est signalé au lieu de fermer l'application

## V2.6.0

**Analyse d'une rando (nouveau) :**

- Le détail d'une rando du Journal propose deux vues : « Carnet » et « Analyse »
- La trace se colore selon la forme, la pente ou la vitesse ; le profil altimétrique se lit en
  distance ou en durée
- « Forme du jour » compare la durée réelle à l'estimation, sépare le temps de marche des pauses,
  et situe montées, plat et descentes par rapport au rythme habituel
- « Déroulé » : une frise des montées, descentes, passages vallonnés ou plats et des pauses, à
  l'échelle du temps, avec la nuit au bivouac entre deux jours
- « Chiffres » : vitesses, altitudes et pentes les plus fortes
- Un arrêt, c'est rester dans un rayon de 15 m pendant au moins 2 minutes. La même définition
  sert à l'analyse, aux durées réelles et au calcul automatique de la vitesse

**Journal et Bilan : durées réelles :**

- Le Journal et le Bilan affichent désormais la durée réelle de chaque rando, avec la part de
  marche (« 7h40 · 80 % de marche »). Pour une rando de plusieurs jours, les nuits ne comptent pas
- Une trace sans horodatage garde une durée estimée, précédée de « ≈ »
- La Planification garde ses durées estimées

**Calculs plus fins, valeurs qui changent :**

- Le dénivelé et la distance sont calculés plus finement : sur les sorties enregistrées, le D+
  baisse d'environ 9 % et la distance d'environ 2 %, pour s'aligner sur les montres de randonnée
- Les valeurs déjà enregistrées sont recalculées au premier lancement après la mise à jour, en
  quelques secondes
- Les vitesses calculées automatiquement (modes Auto et Sélection) sont recalculées dans la
  foulée : les durées estimées peuvent légèrement changer, de même que la meilleure VAM, le record
  de km-effort et la vitesse à plat par mois du Bilan

**Réglages :**

- Liens vers le site de Bivouac et vers la politique de confidentialité, mention de copyright
  sous la version

**Corrections :**

- Les libellés des axes ne se chevauchent plus sur le profil altimétrique, et les valeurs du
  graphique du Bilan ne sont plus tronquées
- Les années restent lisibles en début et en fin de graphique dans le Bilan
- Le bouton « Réinitialiser » de l'écran Ajuster ne passe plus à la ligne
- Un trait sépare le cartouche des totaux de la liste du Journal
- Le bouton de menu du Journal, du Bilan et des Réglages est aligné sur celui de la Planification
- Si la session précédente de Planification ne peut pas être rouverte au lancement, un message
  le dit, et la liste des traces enregistrées reste accessible

## V2.5.1

**Corrections :**

- La restauration d'une sauvegarde ne ferme plus l'application. Elle se rafraîchit sur place et
  affiche immédiatement les données restaurées

**Compatibilité :**

- Compatible Android 17, la version la plus récente, pour que l'application continue de se
  comporter comme prévu sur les appareils les plus récents

**Détails techniques notables :**

- Les versions publiées sont désormais signées par le développeur, ce qui permet de vérifier
  qu'un binaire publié correspond bien au code source

## V2.4.0

**Internationalisation (nouveau) :**

- L'app est désormais disponible en anglais (langue par défaut) et en français. Elle suit la
  langue de l'appareil, ou la langue par application sur Android 13 et plus
- Nombres, dates et durées suivent le format de la langue affichée
- Quelques libellés et termes ont été homogénéisés à cette occasion

## V2.3.0

**Journal, photos : stockage à deux modes (nouveau) :**

- Choix dans les Réglages entre "Qualité d'origine" (copie identique à la photo de la galerie) et
  "Poids allégé" (copie réduite à 2048 px, environ dix fois plus légère). Les nouvelles
  installations démarrent en poids allégé ; les installations qui ont déjà des photos reçoivent une
  proposition au premier lancement (choisir maintenant, plus tard, ou ne plus voir)
- Recompression des photos déjà importées : proposée à la bascule vers le mode allégé, disponible
  ensuite dans les Réglages. Chaque photo est remplacée de façon sûre (nouveau fichier, bascule,
  puis suppression de l'ancien)
- En mode allégé, la visionneuse plein écran affiche l'original de la galerie quand il est encore
  sur le téléphone (montée en qualité transparente)
- Écran "Espace utilisé" dans les Réglages : traces, photos, reste
- Photos manquantes après une restauration : retrouvées automatiquement dans la galerie quand
  l'original y est encore

**Journal, photos : manipulation (nouveau) :**

- "Ajuster" une photo : rotation par quarts de tour et recadrage (coins à proportions conservées,
  côtés libres, déplacement du cadre), non destructif et appliqué à toutes les vues ; bouton
  Réinitialiser
- Visionneuse plein écran en mode édition : barre d'actions Ajuster / Position / Supprimer, légende
  modifiable d'un tap
- Position : repositionner une photo en la faisant glisser le long de la trace (le tiroir descend
  sur la carte, le profil altimétrique suit, Annuler ou Terminé), revenir à la position GPS ou à la
  position déduite de l'heure de prise de vue, retirer une photo de la carte et l'y replacer (badge
  dans la grille)
- Légende par photo, affichée dans la visionneuse et dans la bulle de la carte
- Import : agrandir une photo candidate avant de la choisir, sélection par tap dans la visionneuse
- Un tap sur un groupe de photos sur la carte ouvre tout le groupe dans le carrousel de la bulle,
  et le curseur suit le balayage

**Améliorations :**

- Flèches de direction recalculées selon le zoom et le cadrage, sur tous les jours d'un trek
- Pictos "a une note" et "a des photos" sur chaque ligne du Journal
- Dialogue dédié quand une duplication vers Planification attend derrière la fermeture d'une trace

**Bugfixes :**

- Plusieurs fichiers GPX partagés vers Planification : le choix est désactivé au lieu de perdre en
  silence tous les fichiers après le premier
- Correction de la double instance de l'app quand un GPX est ouvert depuis une autre application
- Désactivation de la connexion réseau au premier démarrage sans aucune interaction (une tuile était
  chargée pour une carte encore invisible)
- Badges de vignette (position approximative, retirée de la carte) désormais lisibles

## V2.2.1

**Bugfix critique :**

- Sur Android 8 à 13, l'import d'une trace GPX échouait systématiquement ("Trace incorrecte ou
  fichier illisible"), rendant l'app inutilisable sur ces versions : l'app ne fonctionnait
  en pratique que sur Android 14+. Corrigé (bibliothèque de lecture GPX s'appuyant sur une API
  Java absente des Android antérieurs, désormais fournie par l'app elle-même). Merci au testeur
  bénévole de la revue F-Droid qui a découvert et documenté le problème.

## V2.2.0

**Journal, photos (nouveau) :**

- Associer des photos de la galerie du téléphone à une randonnée du Journal : positionnées
  automatiquement sur la trace grâce à leurs données GPS, marqueurs sur la carte, carrousel à
  balayage dans la bulle d'un marqueur (avec l'heure de prise de vue), galerie de la sortie et
  visionneuse plein écran
- Sélecteur de photos intégré à l'app plutôt que le sélecteur système d'Android : ce dernier
  supprime la position GPS des photos qu'il transmet, ce qui rendrait leur placement sur la trace
  impossible. D'où deux nouvelles permissions médias (lecture des images, accès à leur
  localisation), demandées uniquement à la première utilisation de la fonctionnalité
- Fonctionnalité entièrement débrayable dans les Réglages ; purge de toutes les photos importées
  possible au même endroit
- Le mode édition d'une randonnée (note, tags, photos) est désormais transactionnel : rien n'est
  modifié tant qu'on n'enregistre pas, et quitter avec des modifications en attente demande
  explicitement quoi en faire (enregistrer, abandonner, ou rester)

**Sauvegarde / restauration :**

- Progression affichée pendant la sauvegarde, la restauration et la purge des photos (dialogue
  bloquant avec compteur) ; les opérations lourdes ne peuvent plus se chevaucher (sauvegarde,
  restauration, imports GPX, import/purge de photos)
- Détection des sauvegardes incomplètes : un fichier de sauvegarde tronqué (transfert interrompu,
  espace insuffisant) est refusé à la restauration au lieu de passer inaperçu

**Bugfixes :**

- Le profil d'altitude d'une trace restait entièrement vide dès qu'un seul point du GPX n'avait
  pas d'altitude : les trous sont désormais comblés par interpolation

## V2.1.0

**Bilan (nouveau) :**

- Nouvel onglet Bilan : vue d'ensemble du Journal : totaux cumulés, graphique de progression
  mensuelle (sorties, km, D+, vitesse, bivouacs) sur tout l'historique, et tes records personnels
  (km-effort, vitesse ascensionnelle, altitude max atteinte, bivouac le plus haut, plus gros trek...).
  Chaque record renvoie directement à la sortie concernée dans le Journal.

**Réglages :**

- Numéro de version et date de build affichés en bas de l'écran, pour identifier précisément quelle
  version tourne sur l'appareil

**Bugfixes :**

- Planification : au tout premier lancement de l'app, l'écran "Aucune trace en préparation" pouvait
  s'afficher brièvement même quand une session précédente était sur le point d'être restaurée
- Planification : après avoir tué puis relancé l'app sur une trace déjà enregistrée en banque, fermer
  l'écran redemandait à tort une confirmation de sauvegarde, et sauvegarder à cette invite dupliquait
  la trace au lieu de simplement fermer

## V2.0.2

**Réglages (nouveau) :**

- Provision de pause réglable dans l'estimation de durée (Vitesse personnalisée) : ajoute une marge
  de temps aux estimations pour tenir compte des pauses (photo, casse-croûte, arrêts...), réglable
  manuellement ou mesurée automatiquement sur le Journal/la sélection selon le mode choisi

**Bugfixes :**

- Le calcul automatique de pénalité D+ (Auto/Sélection) pouvait être surestimé quand un arrêt était
  pris en pleine montée : désormais exclu du calcul, comme c'était déjà le cas sur terrain plat
- Duplication d'une rando du Journal vers Planification : le dialogue de renommage pouvait se
  refermer tout seul avant d'avoir pu taper un nom
- Planification : un trek multi-jours dupliqué depuis le Journal, dont l'enregistrement s'était
  arrêté loin du bivouac un soir, pouvait afficher un trajet fictif sur la carte et gonfler la
  distance totale affichée : même correctif que celui déjà appliqué au Journal
- Une trace mono-jour sans aucun point de bivouac posé n'avait aucun moyen d'export GPX depuis
  Planification, ajouté au menu de la trace
- Ouvrir une trace de la banque devenue illisible affichait un écran d'erreur qui faisait
  disparaître le reste de la liste ; affiche désormais un message ponctuel, sans perturber le reste
- Journal : mise en page de la ligne de bivouac (police des heures, icône) alignée sur le reste de
  l'interface
- Renforce la protection contre un risque théorique de sauvegarde incomplète en cas d'accès
  concurrent à la base pendant l'opération

## V2.0.1

**Bugfixes :**

- Le calcul automatique de vitesse/pénalité D+ (Réglages, mode Auto ou Sélection) pouvait varier
  fortement selon les randonnées présentes dans le Journal ou la sélection, surtout avec peu de
  randonnées (une dizaine ou moins) : corrigé par un calcul plus robuste, à l'intérieur de chaque
  randonnée plutôt qu'en comparant les randonnées entre elles.

## V2.0

**Journal (nouveau) :**

- Importer une ou plusieurs traces GPX déjà réalisées ; plusieurs fichiers sélectionnés ensemble
  sont reconnus comme les jours d'une même sortie plutôt que des randonnées séparées
- Liste chronologique groupée par année, avec distance, durée et dénivelé cumulés
- Détail en lecture seule d'une trace : carte, profil altimétrique, bivouacs relevés automatiquement
  aux coupures entre les jours d'une sortie de plusieurs jours
- Note libre et tags sur chaque rando ; filtrage de la liste par tag
- Sélection multiple de randos pour les superposer sur la même carte
- Suppression d'une rando
- Dupliquer une rando du Journal vers Planification pour reprendre un itinéraire déjà parcouru

**Planification :**

- Même tiroir à trois crans (Synthèse / Profil / Détails) que le Journal, pour une interface
  cohérente entre les deux univers
- L'app se relance sur le dernier univers consulté (Journal ou Planification) ; un fichier GPX reçu
  d'une autre application demande explicitement dans lequel l'ouvrir quand ce n'est pas évident

**Cartographie :**

- Fond de carte satellite (Esri World Imagery), désactivable comme le lien météo depuis les
  nouveaux Réglages
- Flèches de direction sur le tracé, y compris pour les boucles

**Réglages (nouveau) :**

- Écran de réglages, accessible depuis le menu de section
- Vitesse personnalisée pour l'estimation de durée : manuelle (vitesse à plat et pénalité D+
  éditables), automatique (calculée à partir de tout le Journal, recalculée à chaque import) ou par
  sélection de traces représentatives
- Interrupteur pour désactiver les fonctionnalités non libres (fond satellite Esri, lien météo
  Meteoblue)
- Sauvegarde et restauration complètes de la base et des réglages (format ouvert), gestion des
  versions des backups et de l'app

**Divers :**
- La mise à jour depuis n'importe quelle version précédemment publiée de l'app préserve
  intégralement les traces, bivouacs et randonnées déjà enregistrés

**Bugfixes :**

- À l'ouverture d'une trace en Planification, le bas du tracé pouvait rester masqué par le tiroir
  tant qu'on n'appuyait pas sur recentrage
- Le contenu GPX des traces (banque de Planification et session en cours) est désormais stocké
  dans des fichiers plutôt qu'en base, ce qui élimine un risque de plantage à l'ouverture d'une
  trace très volumineuse ou très riche en points
- Après une sauvegarde, plus aucune rando ni trace ne s'ouvrait tant que l'app n'était pas
  redémarrée
- Le filtre par tag du Journal pouvait continuer de retenir un tag qui n'existait plus
- Le dialogue de choix d'univers (Journal ou Planification) pouvait se rouvrir après une rotation
  d'écran
- Fermer une trace reçue depuis une autre application sans jamais l'avoir enregistrée ne prévenait
  pas de la perte, contrairement à une trace déjà enregistrée puis modifiée
- Correction d'un crash possible sur la courbe de dénivelé dans un cas de mesure transitoire de
  hauteur nulle
- Suppression de bulles d'info parasites : au tap manqué près d'une trace, et au clic court sur un
  point de bivouac

## V1.3

**Banque de traces (nouveau) :**

- Enregistrer, renommer, dupliquer, supprimer et lister plusieurs traces planifiées
- Indicateur de modifications non enregistrées, confirmation avant de fermer une trace modifiée
  sans l'enregistrer

**Cartographie :**

- Zoom de départ de la carte adapté à la France quand l'appareil y est configuré

**Bugfixes :**

- L'import d'une trace GPX contenant des données de capteur (fréquence cardiaque, cadence...),
  fréquentes sur les exports de montres/GPS de randonnée, faisait échouer l'import
- En mode paysage, recentrer la carte sur la trace pouvait couper le haut du tracé

## V1.2

**Persistance (nouveau) :**

- La trace en cours et ses points de bivouac sont sauvegardés automatiquement et rouverts au
  lancement de l'app, sauf si un GPX arrive entre-temps depuis une autre application (qui reste
  prioritaire)
- Le fond de carte sélectionné (Standard, Randonnée, Satellite) est mémorisé entre les sessions

**Bugfixes :**

- Le bouton de recentrage bougeait légèrement à l'ouverture et à la fermeture du menu des fonds de
  carte

## V1.1

**Import et affichage :**

- Import d'une trace directement depuis une autre application (ouverture d'un fichier `.gpx` ou
  partage vers l'app), en plus du sélecteur système
- Sélecteur de fonds de carte (Standard, Randonnée OpenTopoMap, Satellite Esri World Imagery,
  Randonnée par défaut)
- Bouton de recentrage sur la trace, qui tient compte de la zone effectivement visible au-dessus
  du tiroir (pas centré sur tout l'écran s'il est en partie masqué)

**Points de bivouac :**

- Altitude du point affichée ; icône météo ouvrant les prévisions (meteoblue, coordonnées du
  point, langue FR/EN selon celle de l'appareil)

**Courbe de dénivelé (nouveau) :**

- Profil altimétrique de la trace complète, affiché dès qu'une trace est chargée
- Repères d'altitude et de distance, espacés régulièrement entre les bornes puis arrondis
- Position de chaque point de bivouac marquée sur la courbe, avec sa distance indiquée sur l'axe ;
  suit le glissement du point en temps réel, avant même de relâcher le geste

**Interface :**

- Hauteur repliée du tiroir ajustée automatiquement à son contenu (au lieu d'une valeur fixe)

**Bugfixes :**

- La trace et les points de bivouac étaient perdus lors d'un changement d'orientation de l'écran
- En mode paysage, le tiroir pouvait masquer l'essentiel de la carte
- Le tableau des segments n'était pas défilable une fois le tiroir déplié en plein écran, rendant
  les points de bivouac au-delà de la première page inatteignables
- Le picto du point de bivouac dans le tableau apparaissait déformé (bords rognés)

## V1

Première version fonctionnelle :

- Import d'une trace GPX
- Positionnement des points de bivouac sur la carte
- Tableau des segments journaliers

**Import et affichage :**

- Import d'un fichier GPX via le sélecteur système (multi-trace/multi-segment aplatis en une
  trace continue)
- Affichage sur fond de carte OSM (osmdroid), trace en pointillés bleus avec contour blanc pour
  ressortir sur tout type de fond
- Zoom automatique sur l'emprise de la trace à l'ouverture (marge de 5 % sur les bords)
- Pictos de départ (vert, "play") et d'arrivée (rouge, "stop") ; picto combiné départ/arrivée en
  cas de boucle

**Points de bivouac :**

- Ajout d'un point en tapant sur la trace (tolérance de 24dp)
- Déplacement par glisser, aimanté en temps réel au point de trace le plus proche
- Suppression depuis le tableau des segments

**Tableau des segments :**

- Généré automatiquement dès le premier point de bivouac posé
- Par segment : distance, durée estimée, D+, D-
- Mise à jour en temps réel pendant le glissement d'un point
- Total général affiché en tête du tiroir, estompé dès qu'il y a des segments (pour ne pas faire
  doublon visuellement)
- Export d'un segment au format GPX, ouverture directe dans une application tierce compatible

**Interface :**

- Tiroir bas extensible (glisser vers le haut) au-dessus d'une carte plein écran
- Icône d'application et pictos de bivouac assortis (tente orange)

**Détails techniques notables :**

- Durée estimée à partir d'une vitesse de base (3,5 km/h) corrigée du D+ selon une règle simplifiée
  proche de Naismith (100 m de D+ ≈ 1 km équivalent plat)

**Limitations connues :**

- Le D- global peut légèrement différer de la somme des segments (lissage d'altitude recalculé
  indépendamment par segment)
- Pas de sauvegarde/reprise d'une session (tout est perdu à la fermeture de l'app)
