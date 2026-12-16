import io
import json
import os
from typing import Optional

import numpy as np
import requests
import tensorflow as tf
from fastapi import FastAPI, File, Form, HTTPException, UploadFile
from PIL import Image, UnidentifiedImageError

from hesap import router as hesap_router

app = FastAPI(title="Domates Hastalık Tespiti ve Karar Destek Sistemi")

# Kullanıcı hesapları ve kullanıcıya özel analiz geçmişi (hesap.py)
app.include_router(hesap_router)

# Model dosyası. Başka bir model denemek için DOMATES_MODEL ortam değişkeni verilebilir.
# Eski model: domates_hastalik_modeli_mobilenet.h5 (geri dönmek için bu satırı ona çevirin)
# v4 (laboratuvar + tarla fotoğraflarıyla eğitilmiş) model dosyası varsa o, yoksa v2 kullanılır.
_V4 = os.path.join("egitim", "modeller", "domates_mobilenetv2_v4_6sinif.h5")
_V2 = os.path.join("egitim", "modeller", "domates_mobilenetv2_v2.h5")
MODEL_YOLU = os.environ.get("DOMATES_MODEL", _V4 if os.path.exists(_V4) else _V2)

# Konum gönderilmezse kullanılan varsayılan (Antalya)
VARSAYILAN_ENLEM = 36.89
VARSAYILAN_BOYLAM = 30.71

# Güven skoru bunun altındaysa kullanıcı uyarılır
DUSUK_GUVEN_ESIGI = 0.60

# Projede kullanılan 6 sınıf (Kırmızı Örümcek ve Sarı Yaprak Kıvırcıklığı Virüsü çıkarıldı)
class_names = [
    'Saglikli',                             # Tomato_healthy
    'Bakteriyel_Leke',                      # Tomato_Bacterial_spot
    'Erken_Yaniklik',                       # Tomato_Early_blight
    'Gec_Yaniklik',                         # Tomato_Late_blight
    'Yaprak_Kufu',                          # Tomato_Leaf_Mold
    'Septorya_Yaprak_Lekesi',               # Tomato_Septoria_leaf_spot
]

model = tf.keras.models.load_model(MODEL_YOLU, compile=False)
_MODEL_CIKIS = model.output_shape[-1]
if _MODEL_CIKIS < len(class_names):
    raise ValueError(f"Model {_MODEL_CIKIS} sınıf veriyor, {len(class_names)} bekleniyordu: {MODEL_YOLU}")

# Güven kalibrasyonu (sıcaklık ölçekleme). Eğitim notebook'u modelin yanına
# <model adı>_kalibrasyon.json yazar; dosya yoksa T=1 (değişiklik yok).
SICAKLIK = 1.0
_KALIBRASYON = os.path.splitext(MODEL_YOLU)[0] + "_kalibrasyon.json"
if os.path.exists(_KALIBRASYON):
    with open(_KALIBRASYON, encoding="utf-8") as _f:
        SICAKLIK = float(json.load(_f).get("sicaklik", 1.0))
print(f"Model: {MODEL_YOLU} | {_MODEL_CIKIS} sınıf | sıcaklık T={SICAKLIK}")


def get_weather_data(latitude: float, longitude: float):
    """Open-Meteo'dan anlık sıcaklık (°C) ve bağıl nem (%) döner. Ulaşılamazsa (None, None)."""
    url = "https://api.open-meteo.com/v1/forecast"
    params = {
        "latitude": latitude,
        "longitude": longitude,
        "current": "temperature_2m,relative_humidity_2m",
        "timezone": "auto",
    }
    try:
        current = requests.get(url, params=params, timeout=8).json()["current"]
        return float(current["temperature_2m"]), float(current["relative_humidity_2m"])
    except Exception:
        return None, None


def predict_image(image_bytes):
    image = Image.open(io.BytesIO(image_bytes)).convert("RGB")
    image = image.resize((224, 224))
    img_array = np.array(image) / 255.0
    img_array = np.expand_dims(img_array, axis=0)

    probs = model.predict(img_array, verbose=0)[0]
    if SICAKLIK != 1.0:
        z = np.log(np.clip(probs, 1e-7, 1.0)) / SICAKLIK
        z = np.exp(z - z.max())
        probs = z / z.sum()
    # Eski 8 sınıflı modeller için: kullanılmayan son iki sınıf atılır. Yeniden normalize
    # EDİLMEZ; böylece görüntü çıkarılan bir sınıfa benziyorsa güven düşük kalır ve
    # kullanıcı "emin değil" uyarısı alır.
    probs = probs[:len(class_names)]
    index = int(np.argmax(probs))
    confidence = float(probs[index])
    return class_names[index], confidence


def _arasinda(deger, alt, ust):
    return deger is not None and alt <= deger <= ust


def karar_destek(disease: str, temp: Optional[float], humidity: Optional[float]) -> str:
    """Hastalık + hava koşullarına göre kural tabanlı öneri üretir.

    Eşikler hastalıkların bilinen gelişme koşullarına dayanır; ilaç seçimi için
    her zaman ruhsatlı ürün ve etiket talimatı esas alınmalıdır.
    """
    nem_yuksek = humidity is not None and humidity > 85

    if disease == "Saglikli":
        if nem_yuksek and _arasinda(temp, 10, 24):
            return ("KORUYUCU UYARI: Bitki sağlıklı ancak serin ve çok nemli hava geç yanıklık için "
                    "uygun. Havalandırmayı artırın, yaprakları ıslatmayın ve bitkileri sık kontrol edin.")
        if nem_yuksek:
            return ("KORUYUCU UYARI: Bitki sağlıklı ancak nem yüksek, mantar hastalıkları için risk var. "
                    "Havalandırmayı artırın ve sulamayı sabah saatlerinde yapın.")
        return "Bitki sağlıklı, rutin bakıma devam edebilirsiniz."

    if disease == "Gec_Yaniklik":
        if nem_yuksek and _arasinda(temp, 10, 24):
            return ("ACİL: Serin ve çok nemli hava hastalığın hızla yayılmasına uygun! 24 saat içinde "
                    "sistemik fungisit uygulayın, yağmurlama sulamayı durdurun, hastalıklı yaprakları "
                    "imha edin ve çevre bitkileri kontrol edin.")
        if nem_yuksek:
            return ("YÜKSEK RİSK: Nem çok yüksek. Sistemik fungisit uygulayın, sulamayı azaltın ve "
                    "hastalıklı yaprakları bahçeden uzaklaştırın.")
        return ("ORTA RİSK: Koruyucu ilaçlama yapın, hastalıklı yaprakları toplayın ve yeni lekeleri "
                "2-3 gün arayla gözlemleyin.")

    if disease == "Erken_Yaniklik":
        if _arasinda(temp, 24, 29) and humidity is not None and humidity > 80:
            return ("YÜKSEK RİSK: Sıcak ve nemli hava erken yanıklığın yayılmasına uygun. Koruyucu "
                    "fungisit uygulayın, alt yaprakları budayın ve yaprakları ıslatmadan dipten sulayın.")
        return ("ORTA RİSK: Lekeli alt yaprakları temizleyin, toprağı malçla örtün ve dengeli gübreleme "
                "yapın. Leke artarsa koruyucu fungisit uygulayın.")

    if disease == "Bakteriyel_Leke":
        if _arasinda(temp, 24, 30) and nem_yuksek:
            return ("YÜKSEK RİSK: Sıcak ve nemli hava bakterinin yayılmasına uygun. Bakır içerikli "
                    "preparat uygulayın, yağmurlama sulamadan kaçının, bitkiler ıslakken çalışmayın ve "
                    "aletleri dezenfekte edin.")
        return ("ORTA RİSK: Hastalıklı yaprakları uzaklaştırın, damla sulama kullanın ve bitkiler "
                "ıslakken dokunmayın. Gerekirse bakır içerikli preparat uygulayın.")

    if disease == "Yaprak_Kufu":
        if nem_yuksek:
            return ("YÜKSEK RİSK: Nem %85'in üzerinde, yaprak küfü bu koşulda hızla yayılır. Sera/ortam "
                    "havalandırmasını hemen artırın, bitki sıklığını azaltın ve fungisit uygulayın.")
        return ("ORTA RİSK: Havalandırmayı artırın, alt yaprakları budayarak hava akışını sağlayın ve "
                "hastalıklı yaprakları uzaklaştırın.")

    if disease == "Septorya_Yaprak_Lekesi":
        if _arasinda(temp, 20, 25) and nem_yuksek:
            return ("YÜKSEK RİSK: Ilık ve nemli hava septoryanın yayılmasına uygun. Hastalıklı alt "
                    "yaprakları hemen toplayın, fungisit uygulayın ve yaprakları ıslatmadan sulayın.")
        return ("ORTA RİSK: Lekeli alt yaprakları toplayıp imha edin, bitki artıklarını temizleyin ve "
                "yağmurlama sulamadan kaçının.")

    return f"{disease} tespit edildi. İlgili hastalık için yerel tarım protokolüne göre müdahale edin."


@app.post("/analyze-leaf/")
def analyze_leaf(
    file: UploadFile = File(...),
    lat: Optional[float] = Form(None),
    lon: Optional[float] = Form(None),
):
    image_bytes = file.file.read()
    try:
        disease, confidence = predict_image(image_bytes)
    except UnidentifiedImageError:
        raise HTTPException(status_code=400, detail="Gönderilen dosya bir resim olarak okunamadı.")

    enlem = lat if lat is not None else VARSAYILAN_ENLEM
    boylam = lon if lon is not None else VARSAYILAN_BOYLAM
    temp, humidity = get_weather_data(enlem, boylam)

    action = karar_destek(disease, temp, humidity)
    if confidence < DUSUK_GUVEN_ESIGI:
        action = ("DİKKAT: Model bu tahminden emin değil. Yaprağı daha net, yakından ve iyi ışıkta "
                  "tekrar çekin. " + action)
    if temp is None:
        action += " (Hava durumu verisine ulaşılamadı; öneri yalnızca görüntüye dayanıyor.)"

    return {
        "AI_Tahmini": disease,
        "Guven_Skoru": f"%{round(confidence * 100, 2)}",
        "Cevresel_Veri": {
            "Sicaklik": "-" if temp is None else f"{temp} °C",
            "Nem": "-" if humidity is None else f"%{humidity:g}",
        },
        "Karar_Destek_Onerisi": action,
        "Konum": {"Enlem": enlem, "Boylam": boylam, "Varsayilan": lat is None or lon is None},
    }
