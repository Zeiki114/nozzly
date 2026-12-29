# Politique de confidentialité

*Dernière mise à jour : 29 décembre 2026*

Nozzly n'a pas de serveur. Elle ne contient ni publicité, ni outil de mesure d'audience.

## Données utilisées

| Donnée | Utilisation | Stockage |
|---|---|---|
| Adresse e-mail et code de connexion | Envoyés à Bambu Lab pour ouvrir la session | Non conservés |
| Jeton de session, identifiant de compte, nom et numéro de série de l'imprimante | Suivre l'imprimante | Espace privé de l'app, sur le téléphone, exclu des sauvegardes et des transferts |
| État de l'impression : nom, progression, températures, problème | Affichage et alertes | Dernier état conservé sur la montre |

## Transmission

- L'app Android communique avec les serveurs de Bambu Lab (`api.bambulab.com` et `us.mqtt.bambulab.com`).
  Si le suivi automatique est activé, elle leur demande régulièrement si une impression est en cours.
- Si l'accès aux notifications est autorisé, l'app regarde seulement si une notification vient de Bambu Handy. Elle n'en
  lit pas le contenu, ne le conserve pas et ne le transmet pas.
- À son ouverture, elle demande à GitHub (`github.com`) si une nouvelle version existe. Aucune donnée personnelle
  n'est jointe à cette demande.
- L'état de l'impression est transmis à la montre par l'application Garmin Connect.
- Pendant le suivi, l'app Android met cet état à disposition sur le téléphone lui-même (`127.0.0.1`), pour que Garmin
  Connect puisse le lire. Il n'est pas accessible depuis le réseau, mais une autre app du téléphone pourrait le lire.
  Il ne contient aucune donnée de compte.

Aucune donnée n'est envoyée au développeur de Nozzly. Les services de Bambu Lab et de Garmin ont leurs propres
politiques de confidentialité.

## Suppression

Le bouton **Se déconnecter** efface les données de compte du téléphone. Désinstaller Nozzly du téléphone et de la
montre supprime toutes les données restantes.

## Contact

Pour toute question, ouvre une [issue](https://github.com/Zeiki114/nozzly/issues).
