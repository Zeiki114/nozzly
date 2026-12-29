<p align="center">
  <img src="docs/images/hero.png" alt="Nozzly, ton impression 3D au poignet">
</p>

<p align="center">
  <a href="https://github.com/Zeiki114/nozzly/actions/workflows/ci.yml"><img src="https://github.com/Zeiki114/nozzly/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/Zeiki114/nozzly/releases/latest"><img src="https://img.shields.io/github/v/release/Zeiki114/nozzly" alt="Version"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/Zeiki114/nozzly" alt="Licence"></a>
</p>

Nozzly affiche l'avancement d'une impression Bambu Lab sur une montre Garmin : pourcentage, temps restant,
heure de fin, couche en cours, températures et problèmes.

**[Télécharger la dernière version](https://github.com/Zeiki114/nozzly/releases/latest)**

| Progression | Problème | Terminé | Détails |
|:---:|:---:|:---:|:---:|
| ![Progression](docs/images/progression.png) | ![Problème](docs/images/probleme.png) | ![Terminé](docs/images/termine.png) | ![Détails](docs/images/details.png) |

> [!NOTE]
> Version bêta, utilisée avec une Forerunner 165 et une A1 mini.

## Fonctionnement

```mermaid
flowchart LR
    A[Imprimante] --> B[Cloud Bambu Lab] --> C[App Android] --> D[Garmin Connect] --> E[Montre]
```

L'app Android suit l'imprimante et transmet son état à la montre. Nozzly est en lecture seule : elle ne peut
ni lancer, ni mettre en pause, ni annuler une impression.

L'app Android met cet état à disposition sur le téléphone, et la montre vient le lire à travers Garmin Connect. Elle
l'envoie aussi par message, quand Garmin Connect le permet.

## Compatibilité

- **Montre** : Garmin Forerunner 165 et 165 Music
- **Téléphone** : Android 8.0 ou plus récent, avec Garmin Connect
- **Langues** : français et anglais
- **Imprimante** : Bambu Lab liée à un compte Bambu Lab (développée pour l'A1 mini)

## Installation

### Téléphone

1. Télécharge `nozzly-x.y.z.apk` depuis la [dernière version](https://github.com/Zeiki114/nozzly/releases/latest).
2. Ouvre le fichier et autorise l'installation.
3. Connecte-toi avec l'adresse e-mail de ton compte Bambu Lab et le code reçu. Le mot de passe n'est jamais demandé.
4. Appuie sur **Activer le suivi automatique**, puis accepte la demande d'Android. Le suivi démarre alors seul à chaque
   impression. Pour le lancer tout de suite, appuie sur **Démarrer le suivi**.

À partir de la version 0.2.1, un bouton apparaît dans l'app quand une nouvelle version est disponible. À la première mise
à jour, Android demande d'autoriser Nozzly à installer des applications.

Pour un démarrage presque immédiat, appuie aussi sur **Démarrer dès la notification Bambu Handy** et autorise l'accès aux
notifications. Nozzly ne lit pas leur contenu. Si Android bloque ce réglage, ouvre les informations de l'app Nozzly, puis
le menu **⋮** et **Autoriser les paramètres restreints**.

Entre deux impressions, l'app demande brièvement à Bambu Lab si une impression a commencé : environ toutes les 2 à
4 minutes quand le téléphone est utilisé, et toutes les 10 à 20 minutes en veille. Les alertes arrivent sur la montre : l'app Android
n'envoie aucune notification. Avant Android 13, le système affiche toutefois une notification discrète pendant le suivi.

### Montre

1. Branche la montre en USB.
2. Copie `nozzly-fr165.prg` (ou `nozzly-fr165m.prg` pour la version Music) dans `GARMIN/Apps`.
3. Débranche la montre et ouvre Nozzly une première fois.

| Bouton | Action |
|---|---|
| START | Actualiser |
| HAUT / BAS | Changer de page |
| HAUT maintenu | Démo, sans imprimante |

## Développement

```text
android/   App Android (Kotlin)
watch/     App Connect IQ (Monkey C)
docs/      Images
```

**Android**, avec un JDK 17 et Gradle 8.9 :

```sh
cd android
gradle testDebugUnitTest assembleDebug
```

**Montre**, avec le [SDK Connect IQ](https://developer.garmin.com/connect-iq/sdk/) et une clé de développeur :

```sh
monkeyc -f watch/monkey.jungle -d fr165 -o nozzly.prg -y developer_key.der
```

Pour ajouter une donnée, lis-la dans `PrintState.merge()`, envoie-la avec `PrintState.toWatch()`, puis reçois-la
dans `PrintModel.apply()` et affiche-la dans `PrintView`.

## Limites connues

- L'accès au cloud Bambu Lab n'est pas officiel et peut cesser de fonctionner.
- Le téléphone doit avoir Internet et rester à portée de la montre.
- Quand Nozzly est fermée sur la montre, l'aperçu peut avoir jusqu'à 5 minutes de retard. Ouvrir Nozzly l'actualise.
- Le suivi garde le téléphone éveillé. Il s'arrête seul après 10 minutes sans impression (30 si le suivi automatique est
  désactivé), ou 3 heures sans nouvelles de l'imprimante.
- La session Bambu Lab expire après environ trois mois. La montre le signale si un suivi est en cours.

## Confidentialité et licence

Nozzly n'a ni serveur, ni publicité, ni statistiques. Voir la [politique de confidentialité](PRIVACY.md).

Code distribué sous [licence MIT](LICENSE). Projet indépendant, non affilié à Bambu Lab ni à Garmin.
