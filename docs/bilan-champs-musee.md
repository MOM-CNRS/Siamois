# Bilan : ce qu'il faut créer pour les besoins du musée (cahier MNP / Ishtar)

> Rédigé le 2026-12-02 à partir de `Analyse_cahier_des_charges_MNP_Ishtar.xlsx` (428 champs) et du RDF « Référentiel national … collections TBL ».
> Détail champ par champ : [bilan-champs-musee.csv](bilan-champs-musee.csv) (clé = identifiant `mn…` du classeur).
> **Le classement est indicatif.** Il croise les 428 champs avec les champs système du socle (`siamois-socle-commun-v2.rdf`) et les types de champ
> du code (`FieldType`). Il n'a pas été relu champ par champ avec le MNP.
> Le classeur et le CSV restent la proposition du collègue, non modifiés : mes désaccords sont consignés ici (§4, §11, §12), pas dans le CSV.
> Le cahier des charges d'origine (`Cahier des charges Ishtar Vdef.pdf`, pages 1 à 74) a été relu le 2026-12-02 : voir §12.

## 0. Croisement refait le 2026-12-03 (th338, RDF th230, gabarit)

Le premier décompte (§1 à §3 ci-dessous, conservés pour mémoire) rapprochait les champs du MNP des champs de Siamois **par leur nom**. Il a été refait en suivant les alignements : champ du MNP (RDF `Referentiel_national_thesaurus_collections_TBL_3`, th230) → concept du référentiel (th326) → concept de th338 (`exactMatch`) → mise en page (`form-layouts/*.json`, types de `default-project/definition.json`). Pour les champs sans alignement, le rapprochement est fait à la main sur le sens (colonne « Niveau d'équivalence » : exact, proche).

Le CSV (`bilan-champs-musee.csv`) porte maintenant, pour chaque champ : `Statut` mis à jour (et `Statut initial`), `Équivalent gabarit`, `Équivalent th338`, `Équivalent référentiel`, `Niveau d'équivalence`, `Table cible`, `Type(s) cible`, `Suite`, `Commentaire`.

**Décision de structure (2026-12-03).** Les traitements, mouvements et études vont dans une seule table « Autre (traitement, mouvement, étude) » (l'actuelle `Study`) avec des types variés. Le RDF distingue `TBL_mouvement` et `TBL_study` ; dans le CSV, les deux sont ramenés à cette table. Le mouvement est un type.

**Table cible : la ventilation du classeur fait foi (2026-12-04).** Le classeur a un onglet « Ventilation » qui range chaque champ dans une ou plusieurs tables (`TBL_*`). Les « onglets » de la fiche mobilier du cahier (Général, Statut, Traitement, Documentation) ne sont que des présentations : une partie de leurs champs appartient à une autre table, ou à une table de liaison (par exemple l'onglet Documentation est une liste de documents associés au mobilier ; l'onglet Traitement liste des études). Le CSV porte la colonne `Tables du classeur (ventilation)`, et `Table cible` en est déduite (la table « Autre » regroupe `TBL_mouvement` et `TBL_study`). 79 champs ont changé de table par rapport au premier classement :

| Changement | Champs | Exemples |
|---|---:|---|
| Mobilier → Autre | 37 | localisation temporaire, mise en dépôt (type Dépôt), champs de récolement et de constat d'état, résidu de prélèvement |
| Mobilier → lien Mobilier ↔ Document | 10 | bibliographie, archives, référence du PSBC, avis de la CTRA, acte administratif lié |
| Mobilier → Document | 8 | type, nom et lieu d'archivage de la ressource du chercheur, objet de l'acte administratif |
| Autre → Mobilier | 7 | champs d'entrée (mode d'acquisition, date d'entrée physique, prix) |
| Autre → lien Autre ↔ Document | 10 | rapports, tableaux, pièces jointes, catalogue, attestation d'assurance |
| Mobilier → Projet | 5 | datation absolue et ses blocs |
| Autre → Document | 4 | demande de reproduction (cadre, image existante, cession, prix) |
| Autres | 8 | propriétaire du terrain (Lieu), conditionnement d'origine et nouveau (Contenant), hiérarchies |

Les 33 champs que le classeur laisse « Hors base » (récolement, sinistre, acquisition, chantier) restent rangés dans « Autre » (décision du 2026-12-03) ; les 4 champs de l'annuaire restent hors base.

**Précision sur le lien étude ↔ document (§3, §6).** Il **existe en base** (table `study_document`, portée par `Document.studies`) ; ce qui manque, c'est son affichage : ni `STUDY.json` ni `DOCUMENT.json` ne le proposent, et `DocumentForm` non plus. Les 12 liens Autre ↔ Document et les 11 liens Mobilier ↔ Document se ramènent donc à ajouter ce lien aux mises en page et à créer les types de document correspondants dans `SIAD.TYPE`.

**410 champs** (428 lignes moins 16 valeurs de vocabulaire et 2 lignes « export / vue »).

| Suite | Champs | Sens |
|---|---:|---|
| Déjà dans le gabarit | 96 | Un champ de th338 est dans une mise en page, un type de `definition.json` ou un champ système. |
| Dans th338, formulaire fixe | 9 | Le champ existe côté projet ou lieu, dont le formulaire n'est pas configurable (décision : il le sera à l'échelle de l'institution). |
| À ajouter gabarit collection | 182 | Champ simple (texte, liste, date, nombre) ou lien document à ajouter aux mises en page : configuration seule. |
| À discuter avant d'aller plus loin | 123 | Nouveau type ou comportement (54), lien entre fiches (≈20), annuaire (3), et champs de types suspendus pour la V1 (récolement, sinistre, chantier, entrées, collection, regroupement, acquisition). |

Les 16 valeurs de vocabulaire (9 valeurs de `SIAST.TYPE`, 5 valeurs de `SIAMD.TYPE`, `SIAS.CAT`, la liste de l'annuaire) sont comptées à part, comme les listes à construire dans th338 (environ 46).

Par table cible :

| Table cible | Champs | Déjà | Formulaire fixe | À ajouter | À discuter |
|---|---:|---:|---:|---:|---:|
| Autre (traitement, mouvement, étude) | 168 | 25 | 0 | 70 | 73 |
| Mobilier | 136 | 43 | 5 | 65 | 23 |
| Document | 42 | 16 | 0 | 20 | 6 |
| Lien Autre ↔ Document | 12 | 0 | 0 | 12 | 0 |
| Lien Mobilier ↔ Document | 11 | 1 | 0 | 10 | 0 |
| Projet | 9 | 1 | 0 | 3 | 5 |
| Lieu | 7 | 1 | 3 | 2 | 1 |
| Contenant | 6 | 3 | 0 | 0 | 3 |
| Toutes les fiches | 4 | 2 | 0 | 0 | 2 |
| Annuaire (hors base) | 3 | 0 | 0 | 0 | 3 |
| Hiérarchie Mobilier | 3 | 1 | 0 | 0 | 2 |
| Hiérarchie Projet, lien Projet ↔ Document | 4 | 0 | 0 | 0 | 4 |
| UE | 2 | 2 | 0 | 0 | 0 |
| Hiérarchie Lieu, lien Projet ↔ Lieu, lien Mobilier ↔ Contenant | 3 | 1 | 1 | 0 | 1 |
| **Total** | **410** | **96** | **9** | **182** | **123** |

**Ce que le croisement corrige.** Les 28 champs que le classeur rapproche d'une colonne du référentiel et que le premier décompte disait absents ont tous, sauf le propriétaire du terrain, un champ dans th338 (lieu de conservation, objectif du prélèvement, condition de conservation, rapport, lieu et période du traitement, droits, nombre d'éléments, etc.). Le MNP ne crée pas ces champs ; il change souvent leur **placement** (par exemple le mode opératoire du prélèvement, système sur le mobilier, MNP sur l'étude), ce que la colonne `Commentaire` signale. 19 champs passent de « à ajouter » à « existant ».

**Écarts th338 / mises en page relevés.** Dans th338 mais sans mise en page : volume du mobilier (`SIAS.volume`), échelle du document (`SIAD.SCALE`), cycle et agent géomorphologique de l'UE (`SIARU.GEOMORPHO`, `GEOMORPHOAGENT`, sans lien avec le MNP).

**Reste vraiment absent de th338 côté référentiel :** le propriétaire du terrain (`proprietaire_parcelle`, `adresse_postale_proprietaire`).

**Limites.** Les équivalences sans alignement (une vingtaine) sont des rapprochements de sens à faire valider. Les formulaires projet et lieu ne sont pas dans `form-layouts/`, donc « Déjà dans le gabarit » ne s'y applique pas. Le contenu réellement chargé en base à partir de `definition.json` n'a pas été vérifié, et les chiffres de §1 à §3 ne sont pas recalculés.

## 1. En chiffres

| Statut | Champs | Sens |
|---|---:|---|
| **Existant** | 91 | Un champ système ou un type existant couvre le besoin (identifiant, matière, classe, poids, TPQ/TAQ, état sanitaire, versement, conservation sélective, géométrie, contenant et lieu permanents, documents, dates d'étude…). |
| **Champ à ajouter** | 236 | Types de champ qui existent déjà : texte (125), liste de vocabulaire (67), date (31), nombre ou mesure (11, dont 5 valeurs de vocabulaire de mesure), oui/non (2). Rien à développer, à configurer. |
| **Nouveau type ou comportement** | 54 | Voir §2. |
| **Lien** | 43 | Relation ou lien avec attributs entre fiches. Voir §3. |
| **Nouvelle entité** | 4 | L'annuaire (voir §4). |

Les 246 champs simples se répartissent ainsi : mobilier 101, étude 105 (une vingtaine de types d'étude, voir §4), document 18, projet 8, lieu 4.
**67 sont des listes de vocabulaire à construire** (motif de restauration, mode d'entrée, nature du sinistre, type de prêt…). C'est du travail de thésaurus, pas de code.

Vérifié le 2026-12-02 (mis à jour après la relecture des affectations, §11) contre les mises en page réelles (`form-layouts/*.json`, qui reprennent le socle) : mobilier 36 champs, étude 10, document 27, contenant 6.
Cinq champs sont à considérer comme existants **indirectement** : catégorie de mobilier (= type `SIAS.CAT`), commentaire interne (= commentaires),
contexte de découverte (déduit du type de projet), commune de provenance et références cadastrales de la découverte (via le lieu de l'UE). À confirmer avec le MNP.

## 2. Nouveaux types ou comportements de champ

Classés par nombre de champs touchés.

| Besoin | Champs | Existe ? | Exemples |
|---|---:|---|---|
| **Contact externe** (personne ou organisation de l'annuaire) | 25 | Non. `SELECT_ONE_PERSON` pointe sur `Person`, qui est un compte utilisateur. | demandeur, assureur, convoyeur, institution propriétaire / affectataire / dépositaire, précédent détenteur, laboratoire, évaluateur |
| **Bloc répétable** (groupe de champs répété) | 12 | Non (aucun type groupe). | datation absolue (type, bien daté, date, commentaire), détermination (+ nombre décompté / estimé), propriétaire du terrain, évaluation du bien |
| **Valeur calculée ou remplie automatiquement** | 7 | Pas de champ calculé. | nombre total d'éléments (somme des déterminations), volume de collections évacuées, vérifié, site des biens (défaut depuis le mobilier) |
| **Valeur historisée** | 4 | L'audit Envers historise la fiche entière, pas une valeur datée affichée dans la fiche. | état de conservation général, altérations, nombre d'éléments vus, date de vérification |
| **Alerte sur une date** | 3 (+1) | Non. | date du prochain contrôle, date de fin du dépôt, fréquence du contrôle (+ date de fin de localisation temporaire) |
| **Texte à valeurs multiples** | 3 | Non (`TEXT` est univalué). | identifiant précédent, identifiant fouille, numéro de laboratoire |

À part : 3 champs de bibliographie (catalogue d'exposition, publication, bibliographie) pour lesquels le cahier souhaite un lien Frantiq ou Zotero. Un champ texte suffit en première version.

**Ce qui n'est pas un champ** et qui revient dans le cahier : mise à jour de plusieurs fiches à partir d'un tableau (constat d'état, liste de colisage), état du bien reporté sur la fiche après un récolement,
règles conditionnelles du type « ne s'affiche que pour un prélèvement » (le moteur de règles actuel les couvre).

## 3. Liens et relations (43 champs)

| Besoin | Champs | Commentaire |
|---|---:|---|
| **Étude ↔ document** (pièce jointe, rapport, tableau, attestation, PV) | 25 | `DocumentForm` ne propose pas de lien vers une étude (seulement UE, mobilier, lieux, phases, contenants). C'est le premier manque. Plusieurs de ces liens portent des attributs (type d'acte, numéro attribué par le chercheur). |
| **Historique de localisation** (mobilier ↔ lieu ou contenant, daté, temporaire / permanent) | 10 | Ni `Movement` (entité héritée, sans écran) ni la liste de contenants ne le portent. |
| **Relations entre fiches** : étude liée, mouvement lié, campagne associée, regroupement de mobiliers, conditionnement d'origine / nouveau | 8 | Relations configurables : le cas simple est couvert, mais le qualificatif unique du lien ne suffit pas pour un lieu de départ / d'arrivée. Le « formulaire du lien » de la conception est prévu « plus tard ». |

## 4. Nouvelles tables

**Une seule entité est vraiment nouvelle : l'annuaire** (personnes et organisations externes, 4 champs propres : type de personne, informations biographiques, historique des affectations, code GAM).
Elle porte aussi les 25 liens du §2. Elle demande une table, un écran, un type de champ et la gestion des doublons.

**Le classeur propose en plus `TBL_mouvement` (88 champs) et un « hors base » de 33 champs** (campagne de récolement, sinistre, acquisition, chantier). Hypothèse à discuter :
**ne pas créer ces tables, les traiter comme des types d'`Étude`.** Le socle v2 dit déjà « Étude = traitement », et le classeur le fait pour le récolement d'un bien.
Le cahier (p.37 à 73) liste **20 types de traitement** : proposition d'acquisition, entrée physique, entrée à l'inventaire, regroupement virtuel, consultation chercheur, prêt pour étude, prêt pour exposition, dépôt sortant, dépôt entrant, examen et analyse scientifique, mouvement, constat d'état, restauration, campagne de récolement, chantier des collections, reconditionnement, prise de vue / numérisation, demande de reproduction, veille sanitaire, sinistre.
Tous partagent les mêmes champs communs (nom, année, dénomination, référence interne, référence, état à prévoir / en cours / abandonné / terminé, responsable de suivi, bien ou panier associé), ce qui colle à `Study`. Leurs autres champs sont des champs simples.
Le cahier demande aussi que ces traitements puissent viser la documentation (pas seulement le mobilier) et se lier entre eux avec une nature du lien (p.37).
Ce qui reste hors de cette hypothèse, c'est le **détail par bien** d'un mouvement (lieu et contenant de départ et d'arrivée), c'est-à-dire le lien du §3.

**« Collection »** (arrêté d'affectation, commission d'acquisition, 4 champs) : deux lectures coexistent.
- Projet de type « Collection » regroupant des opérations, car `ActionUnit` a déjà parents et enfants (ma proposition initiale, reprise par le classeur). Le formulaire du projet n'est pas encore configurable : tant qu'il ne l'est pas (décision : à l'échelle de l'institution), ces champs seraient des champs système, au coût d'une dizaine de fichiers chacun.
- Le cahier hésite (p.16-17 : « module à part » ou « OA globale ») puis écrit p.40 que le traitement **« Entrée à l'inventaire » « pourrait constituer les Collections »**, et que l'ensemble de ces fiches doit s'exporter en registre d'inventaire à 18 colonnes. Dans cette lecture, la Collection est une étude et non un projet, ce qui évite le coût des champs système.
À trancher avec le MNP avant de figer le gabarit.

### Projet ou étude : vérifié dans le code (2026-12-02)

Intuition de départ : certains traitements ou contextes (Collection, campagne de récolement, chantier des collections, sinistre) sont des projets à part entière, qui référencent des éléments d'autres projets. Direction prévue : `Study` devient « Autre » (toute fiche portant sur un ou plusieurs mobiliers, **sans droits propres**), créée dans un projet ; une campagne de récolement peut être un projet ; un projet A pourra plus tard référencer des éléments de B (mécanisme non déterminé).

Ce que le code permet aujourd'hui :

| Question | Constat |
|---|---|
| Une étude peut-elle viser des fiches d'un autre projet ? | **Oui, au niveau des données.** `StudyService.resolveLinks` recharge les unités et mobiliers par leurs seuls identifiants (`findAllById`), sans contrôle de projet. Les tables `study_specimen`, `study_recording_unit`, `study_document` n'ont qu'une clé étrangère de chaque côté. Je n'ai pas vérifié si le sélecteur de l'écran limite l'offre au projet de l'étude (interface React, non lue). |
| Une relation configurable peut-elle relier deux projets ? | **Non.** `RelationLinkService.sameProject` refuse (`CROSS_PROJECT`, « Les deux fiches doivent appartenir au même projet ») et le lien garde un `project_id`. Les règles de relation sont aussi résolues par projet. |
| Une étude a-t-elle des droits propres ? | **Non, elle hérite de son projet.** Les droits d'édition sont contrôlés sur le projet de l'étude (`hasProjectPermission(info, actionUnitId, …)`), et `Study.actionUnit` peut être nul (alors seuls les droits d'instance ou d'organisation comptent). Cela colle à « Autre sans droits propres ». |
| Le formulaire du projet est-il configurable ? | **Pas encore, mais c'est décidé : il sera configurable à l'échelle de l'institution** (et non du projet, qui n'existe pas avant sa création). Le code l'annonce déjà : `ConfigurableTable.PROJECT` est « configured at the institution level » (identifiant et type), mais sans mise en page des champs : `form-layouts/` ne contient que CONTENANT, DOCUMENT, MOBILIER, PHASE, STUDY, UE. En attendant, un champ propre à une campagne ou à une Collection serait un champ système. |
| Suppression | `EntityLinkGuard` bloque la suppression d'un mobilier, d'une UE ou d'un document lié à une étude : le lien étude → bien existe donc dans les deux sens pour les gardes. |

Conséquences pour le choix projet / étude :

1. **Étude ou « Autre » dans un projet** : fonctionne déjà pour viser des biens d'autres projets (à confirmer côté sélecteur). C'est la voie sans coût de développement.
2. **Campagne ou Collection comme projet** : possible seulement avec des champs système tant que le formulaire du projet n'est pas configurable. Le lien d'un projet vers les fiches d'un autre ne peut pas passer par les relations configurables (même projet obligatoire) : il faudra le mécanisme encore indéterminé, ou un lien dédié du type de `study_specimen`.
3. **Ce que le cahier demande aux campagnes et chantiers** (totaux, procès-verbal, agents, traitements liés) est de la configuration de champs. La configuration du formulaire de projet à l'échelle de l'institution (décidée) en est le prérequis : une fois en place, Collection, Campagne, Chantier et Sinistre deviennent des types de projet définis une fois par institution, avec leurs champs et leur format d'identifiant. Le gabarit Musée devra donc aussi poser cette configuration au niveau de l'institution, pas seulement celle des tables d'un projet.
4. **Garder les relations entre études dans un seul projet** : une étude « Autre » rattachée à un chantier-projet resterait dans ce projet, et les liens étude ↔ étude (cahier p.37, 65) fonctionnent sous la règle du même projet.

## 5. Gabarit : un ou deux ?

Un gabarit, aujourd'hui, c'est `default-project/definition.json` (les types de chaque table et leurs formats d'identifiant), plus les mises en page de formulaire. Il existe déjà un second gabarit (`kition-project`).

**Recommandation : garder le gabarit actuel et ajouter un gabarit « Musée » séparé**, plutôt que de grossir l'actuel.

- Les 236 champs simples + les types d'étude noieraient les archéologues de terrain si tout était dans le gabarit actuel.
- Le gabarit Musée peut **reprendre** celui de l'archéologie (UE, mobilier, phase…) et y ajouter ses types d'étude et ses mises en page, sans changer le gabarit existant.
- Le thésaurus (th338) est partagé : les listes musée y sont ajoutées, mais seuls les projets Musée les voient.

**Point d'attention : pas d'héritage entre type et type par défaut** (décision du moteur de règles). Les champs du mobilier sont choisis par type de mobilier (céramique, métal…).
Si les 154 champs musée du mobilier sont portés par chaque type, la mise en page est dupliquée 8 fois. À trancher : une dimension distincte (onglet « fiche musée » commun) ou une génération des mises en page par script.

## 6. Ordre de travail suggéré

Le MNP prévoit lui-même deux temps : d'abord les onglets Général et Mobilier (premier semestre 2025), puis les Traitements (second semestre, selon les coûts) ; le terrain « dur » (opération, UE) est laissé aux SRA. L'ordre ci-dessous peut suivre ce découpage.

### Périmètre de la V1 (décidé le 2026-12-03)

La gestion des collections n'entre pas dans la V1 (calendrier). La V1 intègre les traitements qui sont de simples fiches, c'est-à-dire des études typées (`Study`, appelée à devenir « Autre »).

**Retenus :**

| Lot | Types |
|---|---|
| 1 | Reconditionnement, veille sanitaire, prise de vue / numérisation, restauration, constat d'état, examen et analyse scientifique |
| 1 | **Mouvement** (voir ci-dessous) |
| 2 | Prêt pour étude, consultation chercheur, demande de reproduction, dépôt entrant, dépôt sortant, prêt pour exposition |

**Mouvement en V1 : une fiche, sans propagation.** Le mouvement est le pivot des traitements (neuf types y renvoient, §15), donc il doit exister dès que les types qui s'y rattachent existent. Contenu retenu :
- champs de la fiche : interne ou externe, dates de début et de fin, motif, temporaire ou définitif, observations ;
- biens concernés : le lien étude → mobilier existant (`study_specimen`) ;
- liste de colisage : une pièce jointe, ce qui suppose le lien étude ↔ document (§3, premier manque) ;
- liens « mouvement lié » depuis les autres traitements : relations configurables, valables tant que les deux fiches sont dans le même projet.

Hors V1 pour le mouvement : la mise à jour automatique de la localisation des mobiliers concernés (p.59), le détail par bien (lieu et contenant de départ et d'arrivée, le lien du §3), la génération du bon de sortie.
Conséquence : la localisation du bien se met à jour à la main, ou par un geste explicite du conservateur, jusqu'à la version suivante. À dire clairement au MNP, car c'est ce que le cahier attend le plus d'un mouvement.
L'entité `Movement` (table `specimen_movement`, sans écran) n'est pas réutilisée : le mouvement est un type d'étude.

**Suspendus (collections et sélection fine) :** campagne de récolement, chantier des collections, sinistre, entrée à l'inventaire, proposition d'acquisition, entrée physique, regroupement virtuel. Aussi : projet ou étude pour une collection, panier, lien d'un projet vers les fiches d'un autre (§4).

**Deux points pratiques de la V1 :**
- **Contacts externes :** sans type contact ni annuaire, ces champs (demandeur, assureur, convoyeur, restaurateur, laboratoire) restent en texte libre, ou pointent vers `Person` (comptes et comptes en attente). Les valeurs seront à reprendre quand l'annuaire arrivera.
- **Vocabulaire :** chaque type demande ses listes dans th338, qui n'en contient presque aucune (§13). C'est le gros du travail de la V1, avec la mise en page de chaque type d'étude.

**Ordre de travail général :**

1. **Sans développement** : les 236 champs simples et les 67 listes, dans un gabarit Musée.
2. **Petits développements** : lien étude ↔ document, texte à valeurs multiples, alerte sur date.
3. **Moyens** : annuaire et type contact, bloc répétable, valeur historisée.
4. **À concevoir** : historique de localisation et formulaire du lien (détail par bien d'un mouvement).

## 7. À vérifier

- Si `Study` peut porter une vingtaine de types avec chacun sa mise en page (les types et formats d'identifiant sont déjà par table, la mise en page aussi).
- Si l'historique Envers suffit à répondre aux 4 besoins de valeur historisée.
- Qui, côté MNP, valide le classement des 91 champs « existants » : plusieurs sont des rapprochements de sens (« proposition du SRA » et « proposition de conservation sélective » partagent un champ du Référentiel mais sont deux informations dans le cahier).
- Le cahier a été relu (§12) : le classeur exclut les besoins fonctionnels, listés au §12.
- Le cahier écarte Dossier, Acte administratif et Demandes de traitement (p.16, 37, 74) : vérifier que le classeur n'en compte aucun champ dans ses 428.
- Si Siamois a un équivalent aux « paniers » du cahier (« Bien / panier associé » dans chaque traitement) : non vérifié.
- **Champs additionnels déjà configurés (vérifié le 2026-12-02 dans les bases locales).** Aucun champ musée n'y est configuré. Le seul vrai projet est Kition-Pervolia (`siamois_kition_relations`) :
  16 champs additionnels, tous sur l'UE (altitudes en mesure, auteurs et dates de la fiche, commentaire de datation, fiabilité, homogénéité, inventaire du matériel…).
  Les autres bases ne contiennent que des champs de test. Aucun champ additionnel sur le mobilier, l'étude, le document ou le contenant.
  Deux enseignements : les dimensions peuvent suivre le modèle des altitudes de Kition (champ mesure) ; et Kition a dû garder « Date de création / modification de la fiche » et « Auteurs de la fiche » comme champs, car l'audit ne conserve pas les valeurs d'origine d'une reprise de données.
  Cela nuance le classement « existant » des champs d'administration de la fiche (`mn0256`, `mn0257`) dès qu'il y a une migration.

## 8. Fonctionnalités, vocabulaire, données (ajout du 2026-12-02)

Le CSV a maintenant une colonne **Nature**. Référence : le **template projet basique** (`default-project/definition.json`) ; le projet Kition est un cas particulier et n'entre pas dans le bilan.

| Nature | Champs | Contenu |
|---|---:|---|
| **Donnée** | 323 | Champ de saisie ordinaire (texte, date, nombre, mesure, lien, et 15 champs « oui / non » que le cahier appelle « liste » mais qui sont des booléens). |
| **Vocabulaire** | 67 | Voir ci-dessous. |
| **Fonctionnalité** | 38 | Un comportement, pas une donnée à saisir. Voir ci-dessous. |

**Fonctionnalités (38)** : calcul ou remplissage automatique (18 : totaux d'éléments, volume évacué, valeurs par défaut, 10 totaux de campagne de récolement) ; vue ou colonne d'export de l'inventaire (2) ; droits d'accès / communicabilité (5) ; mise à jour de fiches ou import depuis un tableau (5 : colisage, tableau de constat d'état, tableau de récolement, suivi de veille, liste des biens prélevés) ;
audit et validation de la fiche (4) ; module annuaire (3) ; historique des localisations (1).
S'y ajoutent des **comportements portés par des champs de saisie** (colonne « Fonctionnalité associée ») : lien vers un contact (25), valeur historisée (4), alerte sur date (4), bloc répétable (12).

**Vocabulaire (67)** :
- **51 champs à liste** : le travail est de construire la liste dans le thésaurus (environ 46 listes distinctes une fois fusionnés les doublons : mode d'entrée / mode d'acquisition, statut patrimonial ×2, suites à donner ×2, altérations ×2).
- **16 « champs » qui ne sont pas des champs** (dont 5 valeurs à ajouter au type de mesure : circonférence, volume, trois encombrements) : leurs valeurs sont celles d'un vocabulaire existant. Nature du traitement, type de prêt, type de dépôt, mouvement interne ou externe, mouvement temporaire ou définitif, motif du mouvement, type d'examen, type d'analyse, type de traitement (= valeurs du type d'étude `SIAST.TYPE`) ;
  catégorie de mobilier (= valeurs de `SIAS.CAT`) ; type de personne (= liste de l'annuaire).
- Les **20 modules « Traitement – … »** du cahier sont eux-mêmes des valeurs du type d'étude, pas des ensembles de champs.

## 9. Lien avec le modèle d'export

Le modèle livré (`rapport-operation-national.json`) a **117 colonnes** (99 noms distincts) sur 8 feuilles du chapitre IV. Le classeur rapproche 108 champs du cahier de 76 champs du Référentiel :

| Situation | Champs | Détail |
|---|---:|---|
| **Intégré** | 75 | La colonne existe et est alimentée par un champ système existant. |
| **À brancher** | 23 | La colonne existe dans le modèle, mais le champ musée n'existe pas encore : il faudra l'ajouter à la règle de la colonne (concaténation ou second champ). Exemples : datation absolue, interprétation et période du site, nombres d'éléments estimés / NMI, proposition du SRA, laboratoire, prélèvement détruit, pièces jointes de traitement (colonne `code_rapport`). |
| **Hors modèle** | 10 | La colonne n'est pas dans le modèle : elle appartient à un autre fichier du référentiel. |

Les 10 « hors modèle » :
- **Liste des parcelles et propriétaires (III-5)** : propriétaire du terrain (`proprietaire_parcelle`, `adresse_postale_proprietaire`).
- **Inventaire des contenants (III-4)** : nature, poids, conditionnement d'origine et nouveau conditionnement (`type-taille_contenant`, `poids_contenant`).
- **Fiche signalétique** : références cadastrales du site, opérations du site.
- **Tableau des métadonnées du rapport (II)** : mention obligatoire, droits de l'image (`Rights`).
- **En-tête des inventaires simplifiés (V)** : volume du document.

Le cahier demande en outre d'autres exports que ceux du Référentiel : **Joconde**, **Gam3** (xml, prêts et dépôts), un format **cartel**, le **registre d'inventaire** (18 colonnes) et le **registre des dépôts**. Ce sont d'autres modèles d'export à écrire (§12).

Autrement dit, le modèle ne couvre que le chapitre IV. **Il manque au moins deux modèles** (inventaire des contenants, liste des parcelles et propriétaires) pour exporter ces champs.

À côté de ces 108 champs, **les 87 champs du Référentiel que le cahier ne reprend pas** (page de titre, surfaces, arrêtés, nature de l'aménagement, métadonnées Dublin Core…) sont à 56 absents du modèle. Ils relèvent des chapitres I à III : ce n'est pas le sujet du bilan musée.

## 10. Dépendance au modèle de relations

Sur les 43 champs « lien », seuls **10 dépendent d'un « formulaire du lien »** (un lien qui porte des champs à lui) : acte administratif lié (type, objet, date), chercheur et numéro attribué, références complémentaires, nature et contexte du regroupement de mobiliers, conditionnement d'origine et nouveau, historique des emplacements, liste de colisage (détail par bien).
Les 33 autres sont des liens simples : 21 liens étude ↔ document (donc l'entité Document, pas le modèle de relations), 4 relations simples (étude liée, mouvement lié, campagne associée, relation entre sites) et 8 champs de localisation temporaire qui peuvent être de simples champs de la fiche mobilier si on ne garde que l'état courant.

## 11. Écarts avec l'affectation du classeur (2026-12-02)

J'ai relu les affectations de la feuille « Ventilation ». **63 champs** ont une affectation que je propose de changer (CSV : colonnes « Table(s) du classeur », « Affectation proposée », « Écart avec le classeur », « Motif de l'écart »).
Les autres affectations ne sont pas contestées (annuaire hors base, parcelles et propriétaires dans le lieu, liaisons avec document, récolement d'un bien comme étude).

| # | Champs | Classeur | Proposé | Motif |
|---|---|---|---|---|
| 1 | Longueur, largeur, hauteur, épaisseur, diamètre (`mn0126`–`mn0130`) | mobilier + `TBL_definition_de_mesure` | **existant** : types de mesure `SIAMD.TYPE` | Ces types existent déjà. |
| 1 | Circonférence, volume, 3 encombrements (`mn0131`, `mn0132`, `mn0135`–`mn0137`) | idem | **vocabulaire** : valeurs à ajouter à `SIAMD.TYPE` | Ce ne sont pas des champs de la table des types de mesure. |
| 2 | Datation absolue (`mn0044`–`mn0048`) | projet (+ mobilier) | **Étude (type Datation)** | Les types carbone 14 et dendrochronologie existent déjà dans le gabarit. |
| 3 | Collection : commission, arrêté (`mn0039`–`mn0042`) | `TBL_Projet_Hierarchie` | **projet de type Collection** | Attributs de la collection, pas du lien parent-enfant. |
| 4 | Entrée à l'inventaire, mode d'acquisition (`mn0311`, `mn0314`, `mn0316`–`mn0319`) ; opération et site des biens (`mn0272`, `mn0273`) | mobilier | **Étude (type Entrée)** | Processus ; ils doublent les champs Statut du mobilier. |
| 5 | Chantier des collections (`mn0396`–`mn0400`), description de l'entrée (`mn0315`), lieu du résidu (`mn0357`) | mouvement | **Étude** (les deux premiers), **mobilier** (le dernier) | Ce ne sont pas des mouvements. |
| 6 | Localisation permanente (`mn0067`), temporaire (`mn0069`–`mn0072`) | mouvement | **mobilier** (état courant) + lien d'historique | `storageLocation` existe. |
| 7 | Demande de reproduction (`mn0420`–`mn0423`) | document | **Étude (type Demande de reproduction)** | Une demande, pas un document. |
| 8 | Évaluation (`mn0207`–`mn0211`) | mobilier | **Étude (type Évaluation)** ou bloc répétable | Plusieurs valeurs dans le temps. |
| 9 | Conditionnement d'origine et nouveau (`mn0403`, `mn0405`) | contenant | **lien Étude → Contenant** | Rôles du lien. |
| 10 | Dimensions ou volume, attribution chronoculturelle de l'inventaire (`mn0320`, `mn0321`) | mobilier | **export / vue** | Colonnes d'un registre. |
| 11 | Totaux de campagne de récolement (`mn0377`–`mn0386`), campagne associée (`mn0395`) | hors base | **Étude (type Campagne)**, totaux calculés ; lien Étude ↔ Étude | Calculs, pas de saisie. |

Conséquence sur le gabarit Musée : **le nombre de types d'étude monte** et la table `Étude` porte davantage de champs.
Les chiffres des §1, §8 et §9 ci-dessus tiennent compte de ces écarts.

**Correction après relecture du cahier (§12).** Deux de ces écarts ne tiennent pas :
- **#2 Datation** : le cahier (p.17, 26-27) en fait un **bloc répétable** de la fiche Mobilier (et de l'opération), pas un traitement. Datation n'est pas un type d'étude du cahier.
- **#8 Évaluation** : le cahier (p.32) la décrit comme une **valeur « sous forme de tableau historisant »** dans l'onglet Statut du mobilier. Seule l'option « bloc répétable » du #8 reste valable.
- **#4 Entrée** : le cahier a bien un traitement « Entrée à l'inventaire » (p.40) et un « Entrée physique » (p.39) ; l'écart tient, mais la Collection y est liée (§4).
Les types d'étude à retenir sont donc les 20 du §4, sans Datation ni Évaluation.

## 12. Ce que le cahier d'origine ajoute (relu le 2026-12-02, pages 1 à 74)

Le cahier n'expose que les besoins **non couverts par Ishtar** (p.12). Le classeur, lui, rapproche les champs du Référentiel national. Ni l'un ni l'autre ne compare à Siamois : le bilan ci-dessus le fait.

### 12.1 Besoins fonctionnels hors champs (absents du classeur)

| Besoin | Où dans le cahier | Piste côté Siamois |
|---|---|---|
| **Génération de documents** : convention de prêt, bon de sortie, lettre de décision de prêt ou de dépôt, procès-verbal de récolement | p.40, 47, 49, 52, 58, 59, 64 | Module d'export à étendre (modèles de document, pas seulement de tableau). |
| **Exports** : Joconde, Gam3 (xml), cartel, registre d'inventaire 18 colonnes, registre des dépôts | p.13, 36, 42, 49, 52, 54 | Nouveaux modèles d'export (§9). |
| **Propagation automatique** : OA → mobiliers rattachés (onglet Statut, sens unique) ; récolement → fiche Mobilier ; mouvement ou changement de contenant → localisation de tout le contenu | p.19, 29, 33, 59, 64 | Règle ou service à écrire, avec historique de localisation (§3). |
| **Lieu de conservation hiérarchisé** : organisation > réserve ou galerie > emplacement ; recherche des emplacements vides ; contenants en doublon | p.19 | Liste d'autorité hiérarchique ; l'entité contenant existe. |
| **OA / EA inconnues** : une par collection, avec identifiant unique ; bouton « + mobilier sans OA » ; « mobilier sans UE » distinct de « UE inconnue » ; « Inconnu » accepté dans les champs année | p.16-18 | Écrans du projet (non configurables) et mobilier sans UE. |
| **Désactiver une fiche mobilier** (garde ses liens, sort des statistiques, avec observations) | p.36 | Statut de fiche + filtre des statistiques. |
| **Statistiques** par OA, EA, UE (biens décomptés / estimés, récolés, à restaurer, répartition par catégorie, clic sur un graphique pour lister) | p.17-19, 63 | Non couvert par les listes actuelles. |
| **Profils** : administrateur, administrateur-métier (masque champs et modules), utilisateur ; droits distincts de la fonction de la personne | p.13-15 | À comparer aux rôles existants. |
| **Généralisations** : paniers, modification par lot, fusion, duplication dans tous les modules ; journal des modifications ; champs vides toujours affichés ; recherche croisée entre modules ; reprise d'une collection depuis une autre instance | p.13-15 | À inventorier un par un. |
| **Alertes** : fin de localisation temporaire, prochain contrôle, fin de dépôt (6 mois avant), fréquence de la veille sanitaire, accueil avec alertes | p.14, 21, 28, 32, 50, 71 | §2 compte « 3 (+1) » ; le cahier en donne au moins 5. |
| **Mode hors connexion** (tranche conditionnelle) | p.15 | À écarter du bilan. |

### 12.2 Critique du classeur (proposition du collègue)

Le classeur et le CSV ne sont pas modifiés. Points qui divergent du cahier ou qui méritent discussion :

- **Datation et Évaluation** ne sont pas des traitements dans le cahier (voir §11, correction). Le classeur les rapproche de tables de projet ou de mobilier : le cahier veut des blocs répétables ou un tableau historisé dans la fiche mobilier.
- **Collection** : le classeur la place dans `TBL_Projet_Hierarchie` ; le cahier envisage aussi que ce soit le traitement « Entrée à l'inventaire » (§4).
- **Mouvement** (`TBL_mouvement`, 88 champs) : le cahier en fait un traitement parmi 20, avec peu de champs propres (interne / externe, dates, motif, temporaire / définitif, liste de colisage). Les 88 champs viennent surtout d'autres traitements (prêt, dépôt, chantier) rangés sous cette table.
- **Mobilier d'origine / traité** : le cahier ne distingue pas les deux ; le classeur non plus.
- **Dossier, acte administratif, demandes de traitement** : écartés par le cahier, à vérifier dans le classeur (§7).

### 12.3 Impact sur les chiffres

Aucun chiffre des §1 à §3 ne bouge : ils portent sur les 428 champs du classeur. Ce qui change, c'est l'ajout de ce volet fonctionnel, qui n'est pas dans ces 428 champs, et le nombre de types d'étude (20 dans le cahier).

## 13. Croisement avec le thésaurus th338 (lu en ligne le 2026-12-02)

Source : `thesaurus.mom.fr`, thésaurus th338 (970 concepts, branches `SIAAU`, `SIASU`, `SIARU`, `SIAS`, `SIAST`, `SIAD`, `SIAC`, `SIAPHASE`, `SIAP`, `SIAMD`).
Ni le classeur ni le RDF MNP ne donnent les **valeurs** des listes : celles ci-dessous viennent des énumérations du cahier (p.19 à 73). Les listes que le cahier dit « à définir par chaque structure » ne sont pas comptées comme manquantes : elles relèvent de la configuration de chaque institution.

### 13.1 Déjà dans th338 (à réutiliser)

| Besoin du cahier | Liste th338 |
|---|---|
| Versement à l'État | `SIAS.TRANSFER` (oui, déjà remis, non conservé, disparu, traitement) |
| Conservation sélective | `SIAS.SELECTIVECONSERVATION` |
| Alerte sanitaire | `SIAS.SANITARYALERT` (22 valeurs) |
| Nature du prélèvement | `SIAS.SAMPLINGNATURE` (32 valeurs) |
| Détermination, matière, classe | `SIAS.INTERPRETATION`, `MATIERE`, `CLASS` |
| Chronologie (grandes périodes) | `SIAS.CHRONO` (9 valeurs) |
| Objet / lot | `SIAS.objectOrLot` (Objet, Lot) |
| Catégorie de documentation (écrit, graphique, photo, audiovisuel) | `SIAD.CATEGORY` |
| Support de la documentation | `SIAD.NATURE` (inclut « numérique ») |
| Type d'unité d'enregistrement (stratigraphique, structure, tranchée) | `SIARU.TYPE` |
| Types de mesure : longueur, largeur, hauteur, épaisseur, diamètre, poids | `SIAMD.TYPE` |
| Conditionnement (types de contenant) | `SIAC.TYPE`, en partie |
| Type de datation : carbone 14, dendrochronologie | `SIAST.TYPE` |
| Constat d'état | `SIAST.TYPE` |

### 13.2 Partiel : la liste existe mais ne couvre pas le besoin

| Besoin | Ce qui existe | Ce qui manque |
|---|---|---|
| **Catégorie de mobilier** (inventaire : BAM, VAB, prélèvement, moulage) | `SIAS.CAT` : céramique, métal, lithique, verre, faune, TCA, VAB, prélèvement | BAM, Moulage, Inconnu. Surtout, `SIAS.CAT` est une typologie de matière, alors que le MNP veut les **trois grands groupes d'inventaire** : c'est une autre dimension (voir §14). |
| Objet / lot | Objet, Lot | « Lot incohérent » |
| État sanitaire | stable, stabilisé, instable, critique | « Inconnu » |
| Type de traitement | 25 valeurs de laboratoire et de conservation (stabilisation, consolidation, lavage, flottation, carbone 14…) | **19 des 20 traitements du cahier** (§4). Une partie des valeurs actuelles sont plutôt des opérations sous « Restauration » ou « Examen et analyse ». |
| Type d'analyse et d'examen | radiographie, carbone 14, analyse isotopique, métallographique, lame mince, ADN | Raman, réflectographie IR, PIXE, UV, IR, tomographie |
| Type de contenant / conditionnement | palette, caisse, boîte hermétique, chemise, boîte à archives, sachet, supports numériques | Portoir, boîte carton, boîte de laboratoire, Tyvek ; « sachet » couvre peut-être le Minigrip |
| Type de document | 40 types, tous de fouille | Acte administratif (convention, arrêté), lettre de décision, procès-verbal de récolement, bon de sortie, liste de colisage, attestation d'assurance, rapport de restauration, rapport d'examen ou d'analyse, rapport d'huissier, point de situation, document PSBC |
| Type de projet | Fouille préventive, diagnostic, programmée, sondage, prospection, étude de bâti, étude documentaire | « Fouille ancienne » (p.17), et les types Collection, Campagne, Chantier, Sinistre si on les promeut en projets (§4) |
| Chronologie | 9 grandes périodes | La chronologie fine de Patriarche et l'**attribution culturelle** (sous-période relative, p.27) |
| État de l'étude (à prévoir, en cours, abandonné, terminé) | `SIAAU.STATUS` : En préparation, En cours, Suspendu, Terminé, Abrogé (liste de projet) | Une liste d'état pour l'étude (équivalences possibles : à prévoir ≈ en préparation, abandonné ≈ abrogé) |
| Personne | `SIAP.ROLE` : rôles d'équipe de fouille | Type de personne de l'annuaire (archéologue, chercheur, collectionneur) et types d'organisation (musée, laboratoire, restaurateur, assureur, transporteur) |

### 13.3 Absent de th338 : listes à construire

**Mobilier** : intégrité (complet, archéologiquement complet, fragmentaire) ; priorité PSBC (non, P1, P2, intransportable) ; type, nature et état du marquage (sur étiquette, encre de Chine, marquage musée ou archéo) ; objectif du prélèvement ; domaine fonctionnel ; qualité du type d'objet ; technique ; qualité du type de matériau ; unité de poids ; communicabilité ; est photographié / scanné / lavé (liste oui, non, à prévoir, inconnu) ; suites à donner.

**Entrée et propriété** : mode d'acquisition (don, legs, achat, préemption, affectation, indéterminé, non précisé) ; statut patrimonial (collection patrimoniale, documentaire ou d'étude, dépôt entrant, prêt, collection hébergée) ; règle à appliquer ; propriétaire légitime ; statut de la propriété (réglée, non réglée, en cours, problématique) ; propriétaire après règlement (inventeur, État…) ; avis CTRA et destination après classement ; type d'acte administratif (convention, arrêté) et son état.

**Traitements** : type de prêt (PR, PP, PPP, ARP) ; type de dépôt (à voir avec GAM) ; mouvement interne ou externe, temporaire ou définitif, motif du mouvement ; nature des opérations demandées (consultation simple, observation au microscope, dessin, photographie, numérisation 3D, relevé d'empreintes) ; motif du constat d'état, de la restauration, du reconditionnement, de la veille, de la numérisation, du chantier ; raison du reconditionnement ; nature du risque (infestation, insectes, rongeurs, hygrométrie) ; méthodologie de la veille ; nature du sinistre (infiltrations, incendie, inondation, effondrement) ; priorité d'évacuation ; cadre de la demande de reproduction (étude, publication, exposition) ; cession gratuite ou payante ; nature de la numérisation ; contractualisation ; nature du regroupement (fragments d'un même objet, remontage technologique) ; présence du bien au récolement (vu, sortie temporaire, non vu) ; localisation des biens (réserve, exposé, en dépôt) ; appréciation générale de l'état ; type de ressource d'un chercheur.

**Mesure** : circonférence, volume, encombrement grand côté, petit côté, hauteur (déjà relevés au §11).

**Lieu de conservation** : niveaux organisation > réserve ou galerie > emplacement. `SIASU.TYPE` ne les connaît pas (commune, parcelle, lieu-dit, adresse, site patrimonial, emprise, zone maritime).

### 13.4 À définir par chaque institution (pas du manque)

Mode d'entrée, état de conservation général, altérations, type de dépôt (GAM), identifiant du musée prêteur. Ce sont des listes d'institution, pas du socle.

### 13.5 Bilan

Sur les listes dont le cahier donne des valeurs : environ **14 existent** dans th338, **10 sont partielles**, et **plus de 50 sont à construire**. L'essentiel du manque est dans les traitements et dans l'entrée et la propriété, c'est-à-dire dans les parties que le MNP prévoit en seconde tranche (§6).
Ces décomptes sont indicatifs : je n'ai comparé que les listes dont le cahier énumère des valeurs, pas celles dont il dit seulement « liste de valeurs ».

## 14. Points de vigilance sur le thésaurus

- **`SIAS.CAT` mêle typologie et inventaire.** Y ajouter BAM et Moulage ferait cohabiter « Céramique » et « BAM » dans une même liste. Le cahier veut trois inventaires distincts (BAM, VAB, prélèvement) : mieux vaut une liste « Catégorie d'inventaire » à part, ou à défaut des types de mobilier BAM / VAB / Prélèvement.
- **`SIAST.TYPE` est déjà occupé par des opérations de laboratoire.** Y mettre les 20 traitements du cahier au même niveau mélangerait « Lavage » et « Prêt pour exposition ». Une hiérarchie (Restauration > Nettoyage, Consolidation… ; Examen et analyse > Radiographie, Lame mince…) conserverait les 25 valeurs existantes.
- **Le thésaurus est partagé** : les valeurs muséales (th338 est lu par tous les projets) ne doivent apparaître que dans les projets Musée. Le mécanisme `RELATED_TO_TYPE` (listes par type, skos:related) existe pour les listes par type ; pour une limitation par gabarit, à vérifier.
- **`Intérêt particulier` et `Potentiel d'étude`** existent comme champs système (`SIAS.particularInterest`, `SIAS.studyPotential`) mais sans valeurs : le cahier en fait des listes multivaluées (p.25) alignées sur le Référentiel.

## 15. Liens entre traitements d'après le cahier

Relevé des champs « Traitement lié », « Mouvement lié », « Campagne associée », « Autres traitements liés » et « Suites à donner » (p.37 à 73). Tous les types partagent les champs communs de `TRAITEMENT` (§4) ; seuls les types qui portent un lien vers un autre traitement sont dessinés.

```mermaid
erDiagram
  TRAITEMENT }o--o{ TRAITEMENT : "traitement lie + nature du lien"
  CONSTAT_ETAT }o--o| TRAITEMENT : "traitement lie"
  RESTAURATION }o--o| TRAITEMENT : "traitement lie"
  PRISE_DE_VUE }o--o| TRAITEMENT : "traitement lie"
  VEILLE_SANITAIRE }o--o| TRAITEMENT : "traitement lie"
  PRET_ETUDE }o--o| MOUVEMENT : "mouvement lie"
  PRET_EXPOSITION }o--o| MOUVEMENT : "mouvement lie"
  DEPOT_SORTANT }o--o| MOUVEMENT : "mouvement lie"
  DEPOT_ENTRANT }o--o| MOUVEMENT : "mouvement lie"
  CONSULTATION_CHERCHEUR }o--o| MOUVEMENT : "mouvement lie"
  EXAMEN_ANALYSE }o--o| MOUVEMENT : "mouvement lie"
  CONSTAT_ETAT }o--o| MOUVEMENT : "mouvement lie"
  RESTAURATION }o--o| MOUVEMENT : "mouvement lie"
  PRISE_DE_VUE }o--o| MOUVEMENT : "mouvement lie"
  SINISTRE }o--o{ MOUVEMENT : "evacuation"
  CHANTIER }o--o{ MOUVEMENT : "mouvement associe"
  CHANTIER }o--o| CAMPAGNE_RECOLEMENT : "campagne associee"
  CHANTIER }o--o{ PRISE_DE_VUE : "autres traitements"
  CHANTIER }o--o{ RECONDITIONNEMENT : "autres traitements"
  SINISTRE }o--o{ VEILLE_SANITAIRE : "suites a donner"
  SINISTRE }o--o{ RECONDITIONNEMENT : "suites a donner"
  ENTREE_INVENTAIRE ||--o{ OPERATION : "regroupe (Collection)"
  TRAITEMENT }o--o{ PANIER : "bien ou panier associe"
  PANIER }o--o{ MOBILIER : contient
  TRAITEMENT }o--o{ DOCUMENT : "pieces jointes"
```

Lecture : le mouvement est le traitement pivot (neuf types y renvoient) ; le chantier et le sinistre sont les deux « conteneurs » qui en lient d'autres. Les cardinalités sont déduites du libellé du cahier (un seul « Mouvement lié » par fiche ; « autres traitements liés » au pluriel) et non d'une règle écrite. Le lien entre l'entrée à l'inventaire et l'opération reprend l'hypothèse « Collection » du §4, que le MNP doit confirmer.
