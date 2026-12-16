from fastapi import FastAPI

from hesap import router as hesap_router

app = FastAPI(title="Domates Hastalık Tespiti ve Karar Destek Sistemi")
app.include_router(hesap_router)
