# -*- coding: utf-8 -*-
import sys

sys.path.insert(0, "/home/m/mamarobot4/public_html")
sys.path.insert(1, "/home/m/mamarobot4/venv/lib/python3.11/site-packages")
sys.path.append("/home/m/mamarobot4")

sys.path = [p for p in sys.path if not (p.startswith("/usr/lib/") and p.endswith("/site-packages"))]

from app import app
application = app