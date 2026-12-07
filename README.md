# Tarımda Hastalık Karar ve Destek

Domates yapraklarındaki hastalıkları yapay zeka ile tespit eden ve hava koşullarına göre öneri veren
karar destek sistemi. Bitirme projesi.

## Bileşenler

| Klasör | İçerik |
|---|---|
| `app/` | Android uygulaması (Kotlin): fotoğraf çekme/seçme, analiz, geçmiş, hastalık kartları, hava ve risk |
| `sunucu/` | FastAPI sunucusu: görüntü sınıflandırma + Open-Meteo hava verisi + kural tabanlı öneri |
| `sunucu/egitim/` | Model eğitim notebook'ları, sonuç grafikleri ve tabloları |

## Model

- Veri seti: PlantVillage (Kaggle `emmarex/plantdisease`) domates sınıfları. Veri seti depoda yoktur.
- Mimari: ImageNet ağırlıklı MobileNetV2, transfer öğrenme + fine-tuning
- Bölme: %70 eğitim / %15 doğrulama / %15 test (sınıf oranları korunarak, seed=42)
- Sonuç (`sunucu/egitim/model_egitimi_sonuclu.ipynb`): test doğruluğu %96,4, makro F1 0,958
- Grafikler ve karmaşıklık matrisi: `sunucu/egitim/ciktilar/`
- Projede kullanılan sınıflar: Sağlıklı, Bakteriyel Leke, Erken Yanıklık, Geç Yanıklık, Yaprak Küfü,
  Septorya Yaprak Lekesi. Mevcut model 8 sınıfla eğitildi; sunucu kapsam dışındaki 2 sınıfı kullanmaz.
  6 sınıflı yeniden eğitim için: `sunucu/egitim/model_egitimi_6sinif.ipynb`
- İlk (Colab) eğitim kodu: `sunucu/egitim/ilk_egitim_colab.py`

## Sunucuyu çalıştırma

```powershell
cd sunucu
py -m pip install -r requirements.txt
py -m uvicorn main:app --host 127.0.0.1 --port 8000
```

API: `POST /analyze-leaf/` (multipart): `file` (resim), isteğe bağlı `lat`, `lon`.
Yanıt: `AI_Tahmini`, `Guven_Skoru`, `Cevresel_Veri {Sicaklik, Nem}`, `Karar_Destek_Onerisi`, `Konum`.

## Uygulamayı emülatörde çalıştırma

Projeyi Android Studio ile açıp çalıştırın. Emülatörden sunucuya erişmek için (emülatör her açıldığında bir kez):

```powershell
adb reverse tcp:8000 tcp:8000
```

Uygulamada sunucu adresi: `http://127.0.0.1:8000`
