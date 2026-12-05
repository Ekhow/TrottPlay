#!/usr/bin/env python3
"""TEMPORAIRE : reçoit les enregistrements de balade envoyés par l'app TrottPlay.

Écoute seulement en interne (127.0.0.1:8991). nginx ne lui transmet que les
requêtes POST /depot qui portent la clé TrottPlay. Chaque envoi est rangé dans
/opt/trottplay/enregistrements/ sous un nom horodaté. À supprimer une fois la
vitesse de la trottinette trouvée (voir desinstaller.sh).
"""
import os
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

DOSSIER = "/opt/trottplay/enregistrements"
MAX_OCTETS = 20 * 1024 * 1024
MAX_FICHIERS = 50


class Depot(BaseHTTPRequestHandler):
    def do_POST(self):
        if self.path != "/depot":
            return self.repondre(404, "introuvable")
        taille = int(self.headers.get("Content-Length") or 0)
        if taille <= 0 or taille > MAX_OCTETS:
            return self.repondre(413, "taille refusee")
        os.makedirs(DOSSIER, exist_ok=True)
        if len(os.listdir(DOSSIER)) >= MAX_FICHIERS:
            return self.repondre(507, "trop de fichiers")
        nom = time.strftime("%Y%m%d-%H%M%S") + f"-{os.getpid() % 1000}-{int(time.time() * 1000) % 1000}.csv"
        restant = taille
        with open(os.path.join(DOSSIER, nom), "wb") as f:
            while restant > 0:
                bloc = self.rfile.read(min(65536, restant))
                if not bloc:
                    break
                f.write(bloc)
                restant -= len(bloc)
        self.repondre(200, nom)

    def repondre(self, code, texte):
        corps = texte.encode()
        self.send_response(code)
        self.send_header("Content-Type", "text/plain; charset=utf-8")
        self.send_header("Content-Length", str(len(corps)))
        self.end_headers()
        self.wfile.write(corps)

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    ThreadingHTTPServer(("127.0.0.1", 8991), Depot).serve_forever()
