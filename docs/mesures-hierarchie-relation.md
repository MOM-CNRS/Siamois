# Hiérarchie des UE sur `relation_link` : mesures avant / après (lot 2 allégé, expérimental)

Branche `feat/relations-lot2-ue` (depuis `feat/relations-lot1`). Mise à jour : l'expérience a été menée jusqu'au bout.
`recording_unit_hierarchy` et `recording_unit_hierarchy_aud` sont supprimées (changelogs `2026-12-04-2` et `2026-12-04-3`,
sans reprise de l'historique d'audit) ; la hiérarchie des UE est lue et écrite uniquement sur `relation_link`. Les mesures
ci-dessous ont été prises avant la suppression, table encore présente.

## 1. Décision

**GO conditionnel, avec trois remèdes** (deux sont dans le prototype et mesurés, le troisième est un réglage de base) :

| Régression mesurée (300 000 UE) | Cause | Remède | État |
|---|---|---|---|
| contrôle de boucle du `PATCH` : 0,1 ms → 5 à 27 ms | `REACHES_SQL` descend tout le sous-arbre de l'enfant | poser la question en remontant (parents du futur parent) : 0,15 ms | **fait** (`RelationLinkQueries.reachedFromUpward`, utilisé pour les définitions hiérarchiques) ; testé en Postgres |
| fermeture des ancêtres en une requête : 8 → 450 à 580 ms (refait : 5,9 → 1,6 ms) | le planificateur choisit une jointure par hachage et lit tout `relation_link` (306 000 lignes, large) à chaque niveau | fermeture niveau par niveau côté Java (déjà le cas pour l'arbre, 2 à 3 ms) ; ou `enable_hashjoin=off` local : 14 ms | **fait** : `RecordingUnitHierarchy.ancestorClosure` monte niveau par niveau (une requête d'arêtes indexée par niveau) ; testé. Concerne le chemin du filtre « parents parmi ». La requête récursive reste dans `RelationTreeQueries` (mesurée), sans usage. Mesuré dans la passe finale : 5,9 ms (récursif, ancien) → 1,6 ms (niveau par niveau, 4 requêtes) |
| tri par nombre d'enfants : 53 → 220 ms | compilation JIT déclenchée par une estimation de coût trop haute (14 enfants estimés par source) ; hors JIT : 62 ms contre 45 ms | `jit=off` sur la base, ou `jit_above_cost` relevé | à décider (réglage de base, sans code) : mesuré, 224 → 62 ms |

Après remèdes (passe finale), tout est du même ordre de grandeur que l'existant, parfois meilleur (fil d'Ariane, filtres,
ancêtres du filtre 5,9 → 1,6 ms) ; restent un tri par parents à 83 contre 55 ms, déplier la racine à 61 contre 35 ms. La lecture de la fiche et des listes reste sous 100 ms pour 30 000 UE dans un projet, avec le même nombre de requêtes.
**No-go si** le contrôle de boucle en remontant ou `jit=off` ne sont pas retenus : boucle ×200 (20 ms) et tri par enfants ×4.

Constat à part, **défaut de l'existant** : `recording_unit_hierarchy` n'a pas d'index sur `fk_child_id` (sa clé primaire est
(parent, enfant)). Sans lui, le tri par nombre de parents d'un projet de 30 000 UE prend **1 min 43 s** par exécution
(balayage complet de la table pour chaque UE). Toutes les mesures « avant » ci-dessous sont **avec** un index
`(fk_child_id, fk_parent_id)` ajouté : sans, la comparaison n'a pas de sens. `relation_link` a l'index
`(target_kind, target_id, définition)` d'origine.

## 2. Ce qui est dans le prototype

- `changelog/versions/2026/12/2026-12-04-1.changelog.xml` : champs système -319 (« fait partie de ») et -320 (« contient »)
  si absents, définition simple et hiérarchique (source = parent = champ -320, cible = enfant = champ -319), règle par défaut
  de la plateforme (UE des deux côtés, boucle interdite), reprise `INSERT … SELECT … ON CONFLICT DO NOTHING` avec
  `RAISE NOTICE` (reprises / écartées : deux projets, sans projet, boucle sur soi). Idempotent (vérifié : relance = 0 ligne).
- `RelationTreeQueries` : arêtes parents / enfants, nombres, fermeture des ancêtres, descendants, ancêtres avec profondeur,
  liens d'un propriétaire. Chaque requête filtre sur le type **et** la définition.
- `RelationLinkSpecs` : « a pour parent », « parent parmi », « enfant parmi », « racine dans le contexte », tri par nombre de
  liens (sous-requêtes corrélées). L'identifiant de définition est lu à l'exécution (`RecordingUnitHierarchy.definitionIdOf`).
- `RecordingUnitHierarchy` : porte l'identifiant de définition (via `RelationFieldIndex`), lit par `RelationTreeQueries` et
  écrit par `RelationLinkService.apply` (un `apply` groupé par fiche et par côté). Les erreurs sont reprises sous leur forme
  actuelle (`HierarchyCycleException`, `IllegalStateException`, `IllegalArgumentException`).
- Branché dans `RecordingUnitService` (`setupParents/Childs`, `addHierarchyChild`/`removeHierarchyChild`, `copyRelations`,
  arbre, comptes, ancêtres), `RecordingUnitSortFilterService`, `RecordingUnitSpec`, `RelationField` (constantes parents /
  enfants), `RelationFieldRepository` (graphe), `ProjectStratigraphyQueries`, `EntityBreadcrumbsService`.
- `HierarchyCycleGuard` n'est plus utilisé pour les UE (classe et ses autres usages : conteneurs, mobilier… inchangés).

**Reste sur l'ancienne table** (hors périmètre de la mesure, à traiter si le go est confirmé) : `EntityLinkGuard`,
`ProjectDeletionService`, les requêtes `RecordingUnitRepository` de parent/enfant par institution ou par projet
(`findAllByParent…`, `existsRootChildren…`, `findParentsOf`, `findChildrensOf`), les contrôleurs `/parents` et `/children`
(qui passent par `addHierarchyChild` / `removeHierarchyChild`, donc déjà sur `relation_link`), l'import et les seeders, les
collections JPA `RecordingUnit.parents/children`. Tant que ces points lisent l'ancienne table, **un projet réel ne doit pas
basculer** : il verrait des données figées.

## 3. Méthode

- Jeux synthétiques, PostgreSQL/PostGIS 17-3.5 dans Docker (image amd64 émulée sur arm64 : les temps absolus sont gonflés,
  les rapports tiennent) :
  - **normal** : 3 projets × 120 UE, arbre 5-aire, 4 niveaux, 363 liens ;
  - **excessif** : 10 projets × 30 000 UE = 300 000 UE, arbre 14-aire, 5 niveaux, 305 980 liens, environ 2 % d'UE avec un
    second parent (graphe orienté sans cycle).
- Mesure **côté serveur SQL**, pas HTTP : chaque appel d'API est rejoué par les requêtes exactes qu'il émet (celles du code,
  avant et après), temps = planification + exécution d'`EXPLAIN (ANALYZE, BUFFERS)`, médiane de 5 passes après une passe
  de chauffe (1 à 2 passes pour les requêtes de plus de 3 s). Le nombre de requêtes est le même avant et après par
  construction (remplacement un pour un), sauf le fil d'Ariane (inchangé : une requête par niveau, ou une seule requête
  récursive en variante) et le contrôle de boucle (une requête chacun).
  **Pas de mesure HTTP** : aucune base de démonstration avec utilisateur et permissions n'était disponible ; la mesure de bout
  en bout (JPA, sérialisation, droits) reste à faire sur une copie de la base de production, que cette session n'a pas utilisée.
- Équivalence : 13 couples de requêtes (arêtes, comptes, fermeture, descendants, racines, enfants d'une UE, filtre, aperçus,
  tri par enfants) renvoient **exactement les mêmes lignes** avant et après sur les 300 000 UE.
- Reprise (`2026-12-04-1`) : 363 lignes en 0,13 s ; 305 980 lignes en **6,9 s** (image émulée, psql compris). Relancée : 0 ligne.
- Plans : `EXPLAIN (ANALYZE, BUFFERS)` de chaque requête dans `plans_*.txt` de la session (non versionnés) ; extraits en §6.
- Les requêtes de plus de 40 ms varient d'environ un facteur 1,5 d'un passage à l'autre (caches) : lire les ordres de grandeur,
  pas les écarts de 20 %.
- Scripts : `docs/mesures-hierarchie-relation/` (`gen.sql`, `bench.py`, `extra-definition.sql`, `p.sh`).

## 4. Résultats finaux, 300 000 UE (ms cumulées par appel d'API ; pages de 20 / 100 / 200)

Passe complète refaite **avec le code final** : fermeture des ancêtres niveau par niveau pour le filtre, prédicat de projet
sur les racines de l'arbre, contrôle de boucle en remontant. Jeu : 10 projets de 30 000 UE, ancienne table avec index sur
l'enfant. Les deux dernières lignes du contrôle de boucle « par descente » sont l'ancienne requête (gardée pour la
comparaison) ; la ligne « en remontant » est celle que le code exécute.

| Scénario | Req. avant / après | 20 avant | 20 après | 100 avant | 100 après | 200 avant | 200 après |
|---|---:|---:|---:|---:|---:|---:|---:|
| (a) fiche UE, onglet UE : UE racine (14 enfants) | 4 / 4 | 1.5 | 1.9 | 1.5 | 1.7 | 1.3 | 1.6 |
| (a) fiche UE : UE intermédiaire | 4 / 4 | 1.3 | 1.5 | 1.3 | 1.7 | 1.6 | 1.6 |
| (a) fiche UE : UE feuille | 4 / 4 | 1.4 | 1.7 | 1.1 | 1.4 | 1.1 | 1.8 |
| (b) onglet UE du projet, tableau, page 1 | 8 / 8 | 4.7 | 5.0 | 37.4 | 37.4 | 38.6 | 51.3 |
| (b) tableau, page profonde | 8 / 8 | 4.1 | 4.3 | 29.9 | 30.3 | 29.6 | 30.3 |
| (b) tri par nombre de parents | 1 / 1 | 54.3 | 83.6 | 54.8 | 82.6 | 57.6 | 86.1 |
| (b) tri par nombre d'enfants | 1 / 1 | 53.2 | 218.0 | 52.7 | 224.3 | 53.1 | 196.5 |
| (b) filtre « parent parmi » | 3 / 3 | 1.3 | 0.9 | 1.5 | 0.8 | 1.5 | 0.7 |
| (b) filtre : ancêtres de 1 111 résultats | 1 / 4 | 4.7 | 1.7 | 5.9 | 1.6 | 4.5 | 1.9 |
| (b) filtre : ancêtres de 1 résultat | 1 / 5 | 0.2 | 0.4 | 0.2 | 0.4 | 0.1 | 0.3 |
| (c) arbre : racines | 5 / 5 | 103.8 | 109.0 | 103.5 | 110.5 | 101.5 | 107.2 |
| (c) arbre : déplier la racine | 4 / 4 | 35.6 | 54.7 | 35.4 | 61.1 | 35.5 | 56.3 |
| (c) arbre : déplier une UE intermédiaire | 4 / 4 | 1.2 | 1.5 | 1.3 | 1.2 | 1.4 | 1.1 |
| (c) arbre : recherche à 1 111 résultats | 9 / 9 | 4.5 | 10.0 | 4.6 | 6.5 | 4.2 | 6.5 |
| (c) arbre : recherche à 1 résultat | 11 / 11 | 0.7 | 1.1 | 0.7 | 1.4 | 0.7 | 0.9 |
| (c) fil d'Ariane, une requête par niveau (5) | 5 / 5 | 0.8 | 0.5 | 0.9 | 0.5 | 0.7 | 0.5 |
| (c) fil d'Ariane, une requête récursive | 1 / 1 | 0.1 | 0.3 | 0.1 | 0.1 | 0.1 | 0.1 |
| (c) détail : nombre d'enfants | 1 / 1 | 0.0 | 0.1 | 0.0 | 0.1 | 0.0 | 0.1 |
| (d) PATCH parents : boucle, feuille | 1 / 1 | 0.1 | 0.2 | 0.1 | 0.1 | 0.1 | 0.1 |
| (d) PATCH : boucle, UE à 2 100 descendants (descente) | 1 / 1 | 0.1 | 5.6 | 0.2 | 5.5 | 0.1 | 5.3 |
| (d) PATCH : boucle, racine à 30 000 descendants (descente) | 1 / 1 | 0.1 | 21.7 | 0.1 | 20.2 | 0.1 | 21.0 |
| (d) PATCH : boucle en remontant (code actuel) | 1 / 1 | 0.1 | 0.2 | 0.1 | 0.2 | 0.1 | 0.1 |

## 5. Résultats finaux, 360 UE (ms cumulées)

| Scénario | Req. avant / après | 20 avant | 20 après | 100 avant | 100 après | 200 avant | 200 après |
|---|---:|---:|---:|---:|---:|---:|---:|
| (a) fiche UE, onglet UE : UE racine (14 enfants) | 4 / 4 | 1.2 | 1.6 | 1.1 | 2.0 | 1.2 | 1.7 |
| (a) fiche UE : UE intermédiaire | 4 / 4 | 1.2 | 1.5 | 1.6 | 1.8 | 1.3 | 1.5 |
| (a) fiche UE : UE feuille | 4 / 4 | 1.1 | 1.3 | 1.2 | 1.2 | 1.3 | 1.3 |
| (b) onglet UE du projet, tableau, page 1 | 8 / 8 | 1.4 | 1.7 | 2.1 | 2.4 | 3.5 | 3.6 |
| (b) tableau, page profonde | 8 / 8 | 1.0 | 1.2 | 1.9 | 2.8 | 3.1 | 3.3 |
| (b) tri par nombre de parents | 1 / 1 | 2.0 | 0.5 | 1.8 | 0.6 | 2.0 | 0.5 |
| (b) tri par nombre d'enfants | 1 / 1 | 0.3 | 0.4 | 0.4 | 0.4 | 0.3 | 0.4 |
| (b) filtre « parent parmi » | 3 / 3 | 1.2 | 0.8 | 1.0 | 0.6 | 1.1 | 0.6 |
| (b) filtre : ancêtres de 1 111 résultats | 1 / 3 | 0.3 | 0.4 | 0.1 | 0.5 | 0.2 | 0.3 |
| (b) filtre : ancêtres de 1 résultat | 1 / 4 | 0.2 | 0.3 | 0.2 | 0.3 | 0.4 | 0.3 |
| (c) arbre : racines | 5 / 5 | 1.0 | 2.0 | 1.1 | 1.1 | 1.0 | 1.3 |
| (c) arbre : déplier la racine | 4 / 4 | 1.2 | 1.0 | 0.9 | 1.0 | 1.1 | 1.3 |
| (c) arbre : déplier une UE intermédiaire | 4 / 4 | 0.9 | 0.9 | 0.8 | 0.8 | 0.9 | 0.7 |
| (c) arbre : recherche à 1 111 résultats | 7 / 7 | 0.7 | 0.9 | 1.0 | 1.2 | 0.7 | 1.0 |
| (c) arbre : recherche à 1 résultat | 9 / 9 | 0.6 | 0.9 | 0.6 | 0.7 | 0.5 | 1.8 |
| (c) fil d'Ariane, une requête par niveau (5) | 4 / 4 | 0.5 | 0.4 | 0.5 | 0.4 | 0.5 | 0.4 |
| (c) fil d'Ariane, une requête récursive | 1 / 1 | 0.2 | 0.3 | 0.3 | 0.3 | 0.3 | 0.4 |
| (c) détail : nombre d'enfants | 1 / 1 | 0.0 | 0.1 | 0.1 | 0.1 | 0.0 | 0.1 |
| (d) PATCH parents : boucle, feuille | 1 / 1 | 0.3 | 0.2 | 0.3 | 0.2 | 0.2 | 0.2 |
| (d) PATCH : boucle, UE à 2 100 descendants (descente) | 1 / 1 | 0.3 | 0.3 | 0.3 | 0.4 | 0.2 | 0.3 |
| (d) PATCH : boucle, racine à 30 000 descendants (descente) | 1 / 1 | 0.2 | 0.3 | 0.3 | 0.3 | 0.2 | 0.3 |
| (d) PATCH : boucle en remontant (code actuel) | 1 / 1 | 0.3 | 0.3 | 0.3 | 0.4 | 0.2 | 0.3 |

Tout reste sous 5 ms, avant comme après : à cette échelle la bascule est indolore.

## 5 bis. Effet de `jit=off` (300 000 UE, page 100)

| Scénario | Req. avant / après | JIT actif : avant | JIT actif : après | jit=off : avant | jit=off : après |
|---|---:|---:|---:|---:|---:|
| (a) fiche UE, onglet UE : UE racine (14 enfants) | 4 / 4 | 1.5 | 1.7 | 1.3 | 1.7 |
| (a) fiche UE : UE intermédiaire | 4 / 4 | 1.3 | 1.7 | 1.2 | 1.3 |
| (a) fiche UE : UE feuille | 4 / 4 | 1.1 | 1.4 | 1.3 | 1.3 |
| (b) onglet UE du projet, tableau, page 1 | 8 / 8 | 37.4 | 37.4 | 36.0 | 37.8 |
| (b) tableau, page profonde | 8 / 8 | 29.9 | 30.3 | 29.4 | 29.3 |
| (b) tri par nombre de parents | 1 / 1 | 54.8 | 82.6 | 47.1 | 72.6 |
| (b) tri par nombre d'enfants | 1 / 1 | 52.7 | 224.3 | 45.4 | 61.5 |
| (b) filtre « parent parmi » | 3 / 3 | 1.5 | 0.8 | 1.3 | 0.8 |
| (b) filtre : ancêtres de 1 111 résultats | 1 / 4 | 5.9 | 1.6 | 2.0 | 1.4 |
| (b) filtre : ancêtres de 1 résultat | 1 / 5 | 0.2 | 0.4 | 0.1 | 0.5 |
| (c) arbre : racines | 5 / 5 | 103.5 | 110.5 | 111.3 | 109.5 |
| (c) arbre : déplier la racine | 4 / 4 | 35.4 | 61.1 | 35.8 | 54.9 |
| (c) arbre : déplier une UE intermédiaire | 4 / 4 | 1.3 | 1.2 | 1.0 | 1.2 |
| (c) arbre : recherche à 1 111 résultats | 9 / 9 | 4.6 | 6.5 | 4.3 | 6.8 |
| (c) arbre : recherche à 1 résultat | 11 / 11 | 0.7 | 1.4 | 0.8 | 0.9 |
| (c) fil d'Ariane, une requête par niveau (5) | 5 / 5 | 0.9 | 0.5 | 0.6 | 0.4 |
| (c) fil d'Ariane, une requête récursive | 1 / 1 | 0.1 | 0.1 | 0.1 | 0.2 |
| (c) détail : nombre d'enfants | 1 / 1 | 0.0 | 0.1 | 0.1 | 0.1 |
| (d) PATCH parents : boucle, feuille | 1 / 1 | 0.1 | 0.1 | 0.1 | 0.2 |
| (d) PATCH : boucle, UE à 2 100 descendants (descente) | 1 / 1 | 0.2 | 5.5 | 0.2 | 5.8 |
| (d) PATCH : boucle, racine à 30 000 descendants (descente) | 1 / 1 | 0.1 | 20.2 | 0.2 | 20.7 |
| (d) PATCH : boucle en remontant (code actuel) | 1 / 1 | 0.1 | 0.2 | 0.1 | 0.2 |

- **Seul le tri par nombre d'enfants** est sensible au JIT : 224 → 62 ms (ancien : 53 → 45 ms). Le reste est inchangé.
- Le contrôle de boucle par descente (5,5 et 20 ms) n'est plus dans le code (il remonte : 0,2 ms).
- Variante « deuxième définition hiérarchique » (+299 990 liens, 605 970 au total) mesurée avant les remèdes finaux : la
  première hiérarchie n'est pas dégradée (index `(type, id, définition)` ; les requêtes filtrent toujours sur la définition).
  Non rejouée dans la passe finale.

## 6. Plans de référence

- **Fermeture des ancêtres, d'un coup (après)** : `Recursive Union` ; chaque tour fait `Hash Join` avec `Seq Scan on
  relation_link` (305 980 lignes, 37 661 buffers, ×4 tours, écriture temporaire) : 613 ms. Avec `enable_hashjoin=off` : boucle
  imbriquée sur `idx_relation_link_target`, 14 ms. Avant : boucle imbriquée sur la clé primaire, 9 ms.
- **Tri par nombre d'enfants (après)** : `Index Scan idx_relation_link_source` 30 000 fois (99 328 buffers), 118 ms d'exécution et
  313 ms de compilation JIT (estimé 977 280 de coût). `jit=off` : 64 ms.
- **Contrôle de boucle** : `REACHES_SQL` visite 2 100 (ou 30 000) fiches ; en remontant, au plus la profondeur (5).

## 7. Reste à faire avant un go définitif

1. Mesure HTTP sur une copie de la base de production (JPA, droits, sérialisation) ; duplication de structure, import de
   classeur, suppression de projet (non mesurés ici).
2. Décider `jit=off` (§1).
3. Migrer ou retirer les lectures de l'ancienne table listées au §2, retirer les collections JPA, la suppression des anciennes
   tables et de leur historique (`_aud`) dans un changeset séparé.
4. Un index `(fk_child_id, fk_parent_id)` sur l'ancienne table n'est **pas** ajouté par ce lot (utile seulement si on la garde en lecture).

## Mesures HTTP (de bout en bout)

Banc : `docs/mesures-hierarchie-relation/bench_http.py` (login JWT, 3 appels de chauffe, médiane de 15). Base `siamois_big` (300 000 UE, projet 2 = 30 000 UE), appli Spring en profil dev, Postgres en conteneur amd64 émulé (temps absolus gonflés). « Avant » = code de HEAD (table `recording_unit_hierarchy`, index sur `fk_child_id`), « Après » = prototype. Les réponses ont exactement la même taille dans les deux cas.

| Scénario | Avant (ms) | Après (ms) | Écart |
|---|---|---|---|
| a1 liste, creationTime, 100 | 64 | 62 | = |
| a2 liste, creationTime, 200 | 75 | 80 | = |
| b1 arbre, racines, 100 | 78 | 71 (61 à la 2e passe) | = / mieux |
| b2 arbre, racines, 200 | 78 | 66 | = / mieux |
| c1 enfants d'une UE (arbre), 100 | 42 | 58 (49 à la 2e passe) | +7 à +16 |
| c2 enfants d'une UE (liste), 100 | 39 | 46 | +7 |
| d1 tri parentsCount, 100 | 105 | 149 (133) | +30 à +45 % |
| d2 tri childrenCount, 100 | 97 | 245 (243) | x2,5 |
| e1 recherche + arbre, 100 | 104 | 116 (111) | +7 à +11 % |
| f1 fiche UE | 25 | 26 | = |
| f2 fiche UE avec counts | 23 | 23 | = |

Lecture : lecture courante (liste, arbre, fiche) à parité. Les deux tris par nombre de liens restent plus lents, surtout `childrenCount` (JIT : `jit=off` ramène ce cas à environ 60 ms côté SQL ; décision en attente). Non mesuré en HTTP : écritures, duplication, import, suppression de projet.
