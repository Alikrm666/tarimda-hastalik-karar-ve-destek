from fastapi import FastAPI

from hesap import router as hesap_router

app = FastAPI(title="Tarım Hastalık Karar ve Destek Sistemi")
app.include_router(hesap_router)
