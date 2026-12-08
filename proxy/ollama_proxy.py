import json
import time
import subprocess
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


PC_TAILSCALE_IP = "100.102.116.118"  
PC_PORT = 11434
LISTEN_PORT = 11434
UPSTREAM_TIMEOUT = 120


def get_local_ip() -> str:
    """Выбирает IP ноутбука по приоритету: Wi-Fi -> Ethernet -> прочие локальные."""
    try:
        out = subprocess.check_output(["ip", "-4", "-br", "addr"], text=True)
    except Exception:
        return "не определён (проверьте командой: ip -4 -br addr)"

    ignored = ("lo", "tailscale", "docker", "br-", "veth", "virbr", "wg", "tun")
    candidates = []

    for line in out.splitlines():
        parts = line.split()
        if len(parts) < 3:
            continue
        iface, state = parts[0], parts[1]
        if state == "DOWN" or iface.startswith(ignored):
            continue

        ip = parts[2].split("/")[0]
        if ip.startswith(("127.", "169.254.")):
            continue

        if iface.startswith("wl"):              # 1. Wi-Fi (wlan0, wlp...)
            priority = 1
        elif iface.startswith(("en", "eth")):   # 2. Проводная сеть / USB-модем
            priority = 2
        else:                                   # 3. Прочие локальные сети
            priority = 3

        candidates.append((priority, iface, ip))

    if not candidates:
        return "не определён (нет активного Wi-Fi/LAN)"

    candidates.sort(key=lambda item: item[0])
    _, iface, ip = candidates[0]
    return f"{ip} (интерфейс {iface})"


class OllamaProxyHandler(BaseHTTPRequestHandler):
    def _forward(self, method: str) -> None:
        start = time.time()
        content_length = int(self.headers.get("Content-Length", 0))
        body = self.rfile.read(content_length) if content_length > 0 else None

        target_url = f"http://{PC_TAILSCALE_IP}:{PC_PORT}{self.path}"
        print(f"[->] {self.client_address[0]} {method} {self.path} ({content_length} байт)", flush=True)

        headers = {}
        if "Content-Type" in self.headers:
            headers["Content-Type"] = self.headers["Content-Type"]

        req = urllib.request.Request(target_url, data=body, headers=headers, method=method)

        try:
            with urllib.request.urlopen(req, timeout=UPSTREAM_TIMEOUT) as resp:
                resp_data = resp.read()
                elapsed = time.time() - start
                print(
                    f"[<-] HTTP {resp.status} от ПК за {elapsed:.2f} сек ({len(resp_data)} байт)",
                    flush=True,
                )
                self.send_response(resp.status)
                self.send_header("Content-Type", resp.headers.get("Content-Type", "application/json"))
                self.send_header("Content-Length", str(len(resp_data)))
                self.end_headers()
                self.wfile.write(resp_data)
        except urllib.error.HTTPError as e:
            err_data = e.read()
            elapsed = time.time() - start
            print(f"[!!] Ошибка Ollama HTTP {e.code} за {elapsed:.2f} сек", flush=True)
            self.send_response(e.code)
            self.send_header("Content-Type", e.headers.get("Content-Type", "application/json"))
            self.send_header("Content-Length", str(len(err_data)))
            self.end_headers()
            self.wfile.write(err_data)
        except Exception as e:
            elapsed = time.time() - start
            payload = json.dumps(
                {"error": f"ПК недоступен через Tailscale: {e}"},
                ensure_ascii=False,
            ).encode("utf-8")
            print(f"[!!] Сбой связи с ПК за {elapsed:.2f} сек: {e}", flush=True)
            self.send_response(502)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(payload)))
            self.end_headers()
            self.wfile.write(payload)

    def do_GET(self) -> None:
        self._forward("GET")

    def do_POST(self) -> None:
        self._forward("POST")

    def log_message(self, format: str, *args) -> None:
        pass


if __name__ == "__main__":
    server = ThreadingHTTPServer(("0.0.0.0", LISTEN_PORT), OllamaProxyHandler)
    print("=== Python-прокси для Ollama запущен ===", flush=True)
    print(f"Локальный IP ноутбука (вписывать в телефон): {get_local_ip()}", flush=True)
    print(f"Порт: {LISTEN_PORT}", flush=True)
    print(f"Перенаправление на ПК: http://{PC_TAILSCALE_IP}:{PC_PORT}", flush=True)
    print("Ожидание запросов от телефона... (Ctrl+C для остановки)\n", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nПрокси остановлен.")
        server.server_close()