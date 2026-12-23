# Maquette « EBank, écrans clés »

Copie des planches de la maquette de design (mode clair uniquement), faite pour qu'elles restent dans le dépôt.
Chaque fichier `.dc.html` est une planche ; `canvas.json` donne leur position sur le canevas.

| Fichier | Écran | Largeur |
|---|---|---|
| `Main.dc.html` / `ComptesMobile.dc.html` | Mes comptes (client) | 1280 / 390 |
| `Simulateur.dc.html` / `SimulateurMobile.dc.html` | Simulateur de crédit | 1280 / 390 |
| `Virement.dc.html` / `VirementMobile.dc.html` | Virement entre mes comptes | 1280 / 390 |
| `Assistant.dc.html` / `AssistantMobile.dc.html` | Mon assistant (client) | 1280 / 390 |
| `ConseillerTableau.dc.html` | Conseiller, tableau de bord | 1280 |
| `ConseillerCredits.dc.html` | Conseiller, demandes de crédit | 1280 |
| `Etats.dc.html` | Composants et états (boutons, champs, puces, écrans vides / erreur / succès, mouvement) | 1280 |

Les planches s'appuient sur le moteur de l'outil de design (`support.js`), qui n'est pas copié : ouvertes
directement dans un navigateur, elles ne s'affichent pas telles quelles. Elles servent de référence
(structure, textes, couleurs, tailles, états). Les chiffres qu'elles montrent sont des exemples de maquette.

Jetons de design (repris dans `ebank-frontend/src/styles.scss`) :

- Couleurs : Bleu Majorelle `#2B3FD6` (action, sélection), safran `#F2A922` (un seul accent par écran),
  nuit `#12162B` (texte), fond `#F5F6FA` ; vert et rouge réservés aux états.
- Polices : Bricolage Grotesque (titres, montants), Figtree (texte), chiffres tabulaires.
- Tailles de texte : 14 / 16 / 20 / 30 / 60 px. Espacements : 4 / 8 / 12 / 16 / 24 / 32 / 48 / 64 px.
- Zellige réservé au solde total, à la connexion et aux écrans de succès.
