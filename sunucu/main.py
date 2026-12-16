"""Domates Hastalık Karar Destek Sistemi sunucusu.

Teşhis telefonda (TFLite) yapılır; sunucu yalnızca kullanıcı hesaplarını,
şifre sıfırlamayı ve analiz geçmişinin eşitlenmesini sağlar (hesap.py).

Başlatma: py -m uvicorn main:app --host 127.0.0.1 --port 8000
"""
from fastapi import FastAPI

from hesap import router as hesap_router

app = FastAPI(title="Domates Hastalık Tespiti ve Karar Destek Sistemi")
app.include_router(hesap_router)
