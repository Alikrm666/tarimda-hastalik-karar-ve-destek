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

## Hesap ve geçmişin eşitlenmesi

Uygulama açılışta e-posta ve şifreyle giriş ister. Hesaplar ve her kullanıcının analiz geçmişi sunucuda
tutulur (`sunucu/hesap.py`, veriler `sunucu/veri/` klasöründe: `hesaplar.db` ve `fotolar/`). Bu klasör
kişisel veri içerdiği için depoya konmaz.

- Şifreler açık halde saklanmaz: her kullanıcı için rastgele tuz + scrypt özeti tutulur.
- Girişte telefona rastgele bir oturum anahtarı verilir; sunucuda anahtarın yalnızca SHA-256 özeti durur.
- Telefondaki Room veritabanı (`tarim_dss.db`) yerel önbellektir. Analiz önce telefona yazılır, sonra
  hesaba yüklenir; internet yoksa bekler. Yeni telefonda giriş yapınca geçmiş sunucudan iner.
- Uçlar: `POST /hesap/kayit`, `POST /hesap/giris`, `POST /hesap/cikis`, `GET /hesap/ben`,
  `GET/POST/DELETE /gecmis/`, `DELETE /gecmis/{kimlik}`, `GET /gecmis/{kimlik}/foto`.
- Sınırlama: sunucu HTTP ile çalıştığı için şifre ağda şifrelenmeden gider. Gerçek kullanımda sunucunun
  HTTPS arkasında yayınlanması gerekir.

### Şifre sıfırlama

Giriş ekranında **Şifremi unuttum** → e-posta yazılır → sunucu bu adrese 6 haneli bir kod gönderir →
kod ve yeni şifre yazılır. Şifre değişince diğer telefonlardaki oturumlar kapanır, kullanıcı doğrudan giriş yapmış olur.

- Uçlar: `POST /hesap/sifre-unuttum` (`{"eposta"}`), `POST /hesap/sifre-sifirla` (`{"eposta","kod","yeni_sifre"}`).
- Kod 15 dakika geçerli, en çok 5 kez yanlış girilebilir, tek kullanımlık. Aynı e-postaya 60 saniyede bir,
  saatte en çok 5 kod gönderilir. Kodun kendisi değil tuzlu SHA-256 özeti saklanır (`sifre_sifirlama` tablosu).
- Hesap olsun olmasın aynı yanıt döner; bu uçla hangi e-postaların kayıtlı olduğu öğrenilemez.
- Önerilen yol: ücretsiz Brevo HTTP API'si (günde 300 e-posta). Web bağlantısı (443) kullandığı için
  e-posta portlarını engelleyen ağlarda da çalışır. brevo.com'da hesap açılır, "SMTP & API > API Keys"
  bölümünden anahtar alınır; gönderen adres Brevo'da doğrulanmış olmalı (hesabın e-postası). PowerShell'de bir kez:

  ```powershell
  setx DOMATES_BREVO_ANAHTAR "xkeysib-..."
  setx DOMATES_EPOSTA_GONDEREN "brevo.hesabindaki.adres@gmail.com"
  ```

- Brevo ayarı yoksa Gmail SMTP denenir (465, olmazsa 587). Ayarlar koda gömülmez, ortam değişkeninden okunur
  (Gmail hesabında 2 adımlı doğrulama açık olmalı; https://myaccount.google.com/apppasswords adresinden
  16 haneli bir "uygulama şifresi" alınır). PowerShell'de bir kez:

  ```powershell
  setx DOMATES_SMTP_KULLANICI "gonderen.adres@gmail.com"
  setx DOMATES_SMTP_SIFRE "xxxx xxxx xxxx xxxx"
  ```

  Sonra PowerShell'i kapatıp yeniden açın ve sunucuyu başlatın. İsteğe bağlı: `DOMATES_SMTP_SUNUCU`
  (varsayılan smtp.gmail.com), `DOMATES_SMTP_PORT` (varsayılan 465).
- Her gönderim denemesi `sunucu/veri/eposta_gunlugu.txt` dosyasına yazılır (anahtar/şifre yazılmaz).
- Ayar yapılmamışsa kod e-postayla gitmez, sunucunun konsoluna `[ŞİFRE SIFIRLAMA] ... kod: 123456`
  olarak yazılır (yalnızca yerel deneme için).

## Uygulamayı emülatörde çalıştırma

Projeyi Android Studio ile açıp çalıştırın. Emülatörden sunucuya erişmek için (emülatör her açıldığında bir kez):

```powershell
adb reverse tcp:8000 tcp:8000
```

Uygulamada sunucu adresi: `http://127.0.0.1:8000`
