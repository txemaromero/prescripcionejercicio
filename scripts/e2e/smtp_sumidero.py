"""Servidor SMTP mínimo para pruebas: acepta cualquier correo y lo añade a un fichero (sin TLS ni AUTH).

Uso: python smtp_sumidero.py [puerto=2525] [fichero=correos.txt] [dirección=127.0.0.1]
(en un contenedor, dirección 0.0.0.0 para que app-web lo alcance por la red de Compose).
"""
import socketserver
import sys

SALIDA = sys.argv[2] if len(sys.argv) > 2 else "correos.txt"


class Manejador(socketserver.StreamRequestHandler):
    def responder(self, linea):
        self.wfile.write((linea + "\r\n").encode("ascii"))

    def handle(self):
        self.responder("220 sumidero-smtp listo")
        datos = False
        mensaje = []
        while True:
            linea = self.rfile.readline()
            if not linea:
                return
            texto = linea.decode("utf-8", "replace").rstrip("\r\n")
            if datos:
                if texto == ".":
                    datos = False
                    with open(SALIDA, "a", encoding="utf-8") as f:
                        f.write("\n".join(mensaje) + "\n=====FIN=====\n")
                    mensaje = []
                    self.responder("250 OK mensaje recibido")
                else:
                    mensaje.append(texto[1:] if texto.startswith("..") else texto)
                continue
            orden = texto.upper()
            if orden.startswith("EHLO"):
                self.responder("250-sumidero")
                self.responder("250 8BITMIME")
            elif orden.startswith("HELO"):
                self.responder("250 sumidero")
            elif orden.startswith("DATA"):
                datos = True
                self.responder("354 fin con <CRLF>.<CRLF>")
            elif orden.startswith("QUIT"):
                self.responder("221 adios")
                return
            else:
                self.responder("250 OK")


class Servidor(socketserver.ThreadingTCPServer):
    allow_reuse_address = True
    daemon_threads = True


if __name__ == "__main__":
    puerto = int(sys.argv[1]) if len(sys.argv) > 1 else 2525
    direccion = sys.argv[3] if len(sys.argv) > 3 else "127.0.0.1"
    with Servidor((direccion, puerto), Manejador) as servidor:
        print("Sumidero SMTP en %s:%d -> %s" % (direccion, puerto, SALIDA), flush=True)
        servidor.serve_forever()
