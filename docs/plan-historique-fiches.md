# Plan : vue historique des fiches

Statut : proposé, non commencé (2026-12-08).

## Objectif

Afficher sur chaque fiche (Projet, Lieu, UE, Mobilier, Phase, Contenant, Document, Étude) la liste des
modifications : date, auteur, champs modifiés, ancienne et nouvelle valeur.

L'audit doit être complété **avant** l'écran : ce qui n'est pas enregistré est perdu.

## État actuel

Constats tirés de la lecture du code et des migrations, sans test en base.

**Historisé (Envers)** : les champs propres des fiches (hors exceptions ci-dessous), les mouvements, la
chronologie (UE, mobilier), les matériaux, les périodes et sujets du projet, les liens `relation_link`.

**Non historisé** :

| Quoi | Détail |
|---|---|
| Champs additionnels | `CustomFieldAnswer`, `FormConfigAnswer`, champs à la volée |
| Mesures | `MeasurementAnswer` : seule la référence est auditée, pas la valeur |
| Contenant | longueur, largeur, hauteur, poids |
| Document | auteurs, contributeurs, mots-clés, natures de support, rattachements |
| Mobilier | auteurs, collecteurs |
| UE | contributeurs |
| Phase | périodes, mots-clés |
| Projet | localisation principale |
| Toutes les fiches | statut de validation, validé par, validé le (`TraceableEntity`) |

**Écritures qui contournent Envers** : changement de type en masse (`updateTypeByIds`, UE et mobilier),
changement de projet d'un document (`DocumentRepository`, SQL natif), suppression des liens par trigger.

## Lots

### Lot 1 : champs additionnels et mesures

- Auditer `FormConfigAnswer`, `CustomFieldAnswer` et ses sous-classes, y compris les listes (concepts,
  personnes) et les valeurs non mappées directement (lieux, projets).
- Auditer `MeasurementAnswer`.
- Créer les tables `_AUD` et les colonnes `_mod` par Liquibase.
- Vérifier au préalable comment les réponses sont enregistrées : une suppression suivie d'une recréation à
  chaque sauvegarde produirait de fausses modifications.
- Rattacher ces révisions à la fiche : une modification d'un seul champ additionnel ne crée pas de révision
  sur la fiche elle-même.

**Terminé quand** : modifier un champ additionnel ou la valeur d'une mesure produit une révision avec
l'ancienne et la nouvelle valeur, vérifié par un test pour chaque type de réponse.

### Lot 2 : champs système non audités

- Retirer les `@NotAudited` du tableau ci-dessus et créer les tables de jointure `_AUD`.
- Auditer les champs de validation de `TraceableEntity`.
- Pour les rattachements des documents, voir la décision 2.

**Terminé quand** : chaque ligne du tableau (hors lot 1) a un test montrant la révision.

### Lot 3 : écritures qui contournent l'audit

- Changement de type en masse et changement de projet d'un document : passer par les entités, par paquets.
- Suppression par trigger : voir la décision 3.

**Terminé quand** : ces opérations laissent une révision avec son auteur.

### Lot 4 : API d'historique

- Un endpoint générique par type de fiche, à partir de celui du projet.
- Fusionner par révision : la fiche, ses champs additionnels, ses mesures, et `relation_link_aud` interrogée
  côté source **et** côté cible.
- Calculer les champs modifiés avec les colonnes `_mod`, puis résoudre les libellés (concepts, personnes,
  fiches liées, y compris supprimées).
- Paginer, et appliquer les droits de lecture de la fiche. Pour une relation, ne pas révéler une fiche liée
  que l'utilisateur ne peut pas voir.

**Terminé quand** : une requête renvoie l'historique complet et paginé d'une fiche, avec un nombre de requêtes
SQL qui ne croît pas avec le nombre de champs.

### Lot 5 : vue React

- Un composant commun à toutes les fiches : chronologie des révisions, détail champ par champ.
- Mêmes libellés et mêmes formats de valeur que la fiche.
- Défilement propre au panneau.

**Terminé quand** : la vue est accessible depuis les huit types de fiches et vérifiée dans l'application.

## Décisions à prendre

1. **Données existantes** : créer une révision initiale pour les réponses, mesures et listes déjà en base ?
   Recommandé, sinon la première modification n'aura pas d'ancienne valeur.
2. **Rattachements des documents** : auditer les tables de jointure actuelles, ou les migrer d'abord vers
   `relation_link` ?
3. **Suppression d'une fiche** : faut-il voir sur les fiches voisines que le lien a disparu ? Si oui,
   supprimer les liens dans le service avant de supprimer la fiche.
4. **Anciennes relations** : à vérifier, les tables `*_hierarchy_aud` et `stratigraphic_relationship_aud`
   peuvent contenir un historique antérieur à `relation_link`. Faut-il l'afficher ?
