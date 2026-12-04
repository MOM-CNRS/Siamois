# Gestion des collections : bilan du cahier des charges du Musée national de Préhistoire et modèle de projet SIAMOIS

Rédigé le 2026-12-04. Détail ligne par ligne dans `bilan-champs-musee.csv` (428 lignes du cahier, une colonne « Intégration » donne le sort de chacune).

## 1. Ce qui a été fait

| Livrable | Contenu | État |
|---|---|---|
| **Thésaurus additionnel (th349)** | 176 champs nouveaux, rangés sous leur table (mobilier 66, « Autre » 83, document 22, projet 3, lieu 2). Chaque définition cite sa source (SIAMOIS 2026, Musée national de Préhistoire, page du cahier). Les champs à liste (46) portent leur code mais pas de valeurs. | **Privé sur OpenTheso**, rien de public |
| **Ajouts au th338** (socle commun) | Type « Mouvement » ; champs date de début, date de fin, transporteur spécialisé ; relations lieu et contenant d'origine / de destination. | Fait |
| **Modèle de projet par défaut** | Prend le type « Mouvement » et ses 3 champs + 4 relations. Les champs de la table « Autre » ne sont pas tous repris : seulement ceux du mouvement. | Fait (à tester dans l'application) |
| **Modèle « Musée et collection »** | Étend le modèle par défaut avec le th349 : 154 champs additionnels et 16 relations (lieux, contenants, documents, autres fiches). Aucune colonne en base : ce sont des champs additionnels. | Fait, **désactivé par défaut** (voir §4) |
| **Table « Autre »** | Nouveau nom dans l'interface : « Autres », description « Études, traitements, mouvements et autres ». | Fait |

## 2. Bilan chiffré (428 lignes du cahier)

| Sort | Lignes |
|---|---|
| Déjà dans SIAMOIS (gabarit ou th338) | 111 |
| Ajoutés au th349 (modèle Musée et collection) | 176 |
| Ajoutés au th338 (modèle par défaut) | 4 |
| À ajouter plus tard : pièces jointes et liens vers des documents, une dimension | 22 |
| Valeurs de listes à ajouter au th338 plus tard | 8 |
| **À discuter** | **107** |

Les 107 lignes à discuter se répartissent ainsi :
- 51 champs qui demandent un nouveau comportement (blocs répétables, personnes, institutions, calculs) ;
- 38 champs simples, surtout du récolement, du chantier des collections et du sinistre, dont les types de fiche n'existent pas encore ;
- 15 liens (regroupements virtuels, hiérarchies, historique des emplacements, liens projet ↔ document) ;
- 3 entités de l'annuaire, hors base.

## 3. Choix de structure

- **Une table « Autre » unique** pour mouvement, étude et traitement, avec des types variés. Chacun peut ajouter ses propres vues (études, traitements, mouvements) sans nouvelle table.
- **Champs additionnels, pas de colonnes** : les champs du th349 se créent par type, sans migration de la base. Les relations entre fiches utilisent le nouveau modèle de relations (lot 10) : lieu, contenant, document, autre fiche.
- **Le th349 ne contient pas de types.** Les types propres au cahier (dépôt, prêt pour exposition, restauration, sinistre…) n'existent ni dans le th338 ni dans le th349 : les champs qui leur sont destinés ne sont pas créés tant que les types manquent. Liste des types et de leurs champs à faire.
- **Projet et lieu** : les fiches Projet et Lieu n'ont pas de configuration de champs additionnels par projet. Cinq champs (transcription de l'inventaire, commentaires de versement et de gestion, description du site, circonstances de la découverte) sont dans le th349 mais pas dans le modèle de projet. Leur configuration au niveau de l'institution est un lot séparé.

## 4. Mise en service

- Le modèle « Musée et collection » n'est ni proposé ni accepté tant que `siamois.project-templates.collection.enabled` (variable `SIAMOIS_TEMPLATE_COLLECTION_ENABLED`) vaut `false`, sa valeur par défaut.
- Le th349 n'est pas importé au démarrage de SIAMOIS. Le modèle ne lit pas le th349 : il en reprend les libellés, les définitions et les identifiants de concept, enregistrés dans `collection-project/definition.json`.
- Pour ouvrir : rendre le th349 public, puis passer l'option à `true`.

## 5. Points à valider avec les collègues

1. **Accord pour publier le th349** (et le modèle de projet qui en découle).
2. **Projet ou fiche « Autre » ?** Certains traitements du cahier relèvent de la table « Autre » ; d'autres, comme le « panier », se lisent parfois comme un projet (options de base, rôles, permissions) et parfois comme une simple liste liée à une fiche. Cela dépend de l'usage prévu : un seul projet pour toutes les collections ?
3. **Types à ajouter** : confirmer la liste des types de la table « Autre » et de document propres au cahier.
4. **Champs à discuter** (107) : personnes et institutions, blocs répétables (évaluations, datations), récolement, chantier des collections, sinistre, regroupements virtuels.
5. **Fonctions futures** : certaines demandes du cahier pourraient servir aussi hors collections.
6. **Cahier des charges** : plusieurs besoins pourraient s'écrire autrement en partant des possibilités de SIAMOIS.

## 6. Limites

- Aucun test sur une vraie base : seuls les tests unitaires passent. À valider en créant un projet depuis le modèle par défaut, puis depuis le modèle « Musée et collection », une fois activé.
- Les équivalences entre champs du cahier et champs SIAMOIS sont vérifiées par alignement (th338, gabarit, référentiel), pas par le seul nom. Quelques équivalents probables restent signalés « à confirmer » dans le CSV (début et fin du mouvement, date du prélèvement, commentaire de dimensions).
- Le CSV comporte des colonnes « Concept th338 ajouté » et « Concept th349 », qui donnent l'identifiant du concept pour chaque champ concerné.
