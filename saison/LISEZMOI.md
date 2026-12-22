# Les 4 Saisons (Fabric, Minecraft 26.4.1)

## Fabriquer le fichier .jar (sans rien installer)
1. Crée un compte sur github.com puis un nouveau dépôt.
2. Décompresse ce zip et envoie TOUT son contenu dans le dépôt, y compris le dossier `.github`
   (s'il est caché : GitHub > Add file > Create new file, nomme-le `.github/workflows/build.yml` et colle le contenu).
3. Onglet Actions > build > attends la coche verte > télécharge `mod-saisons`.
En cas de croix rouge, copie-moi les lignes d'erreur.

Sur ton PC, avec Java 25 et Gradle 9.9.4 : `gradle build`, le jar est dans `build/libs`.

## Installer
1. Installe Fabric Loader 0.20.1 pour 26.4.1 (Java 25).
2. Mets le jar du mod et Fabric API 0.170.0+26.4.1 dans le dossier `mods`.
3. En LAN ou sur serveur : le serveur ET chaque joueur ont besoin des deux.

## Commandes
`/saison`, `/saison ete|hiver|printemps|automne`, `/saison jour 1-15` (opérateur / triches activées).

Fais d'abord un essai dans un NOUVEAU monde, ou sauvegarde le tien : le mod modifie des blocs.
Avant de désinstaller : fais `/saison ete` et promène-toi pour faire revenir les feuilles.
