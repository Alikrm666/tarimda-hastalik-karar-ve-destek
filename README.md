# Tarımda Hastalık Karar ve Destek

Domates yapraklarındaki hastalıkları yapay zeka ile tespit eden ve hava koşullarına göre öneri veren
karar destek sistemi. Bitirme projesi.

## Bileşenler

| Klasör | İçerik |
|---|---|
| `app/` | Android uygulaması (Kotlin): fotoğraf, cihazda teşhis (TFLite), geçmiş, hastalık kartları, hava ve risk, ilaçlama hatırlatıcısı |
| `sunucu/` | FastAPI sunucusu: kullanıcı hesapları, şifre sıfırlama, analiz geçmişinin eşitlenmesi |
| `egitim/` | v5 ve v6 model eğitim defterleri ve sonuçları (`ciktilar_v5/`, `ciktilar_v6/`) |
| `sunucu/egitim/` | Önceki modellerin (v2, v4) eğitim defterleri, sonuçları ve `.h5` modelleri |

## Model (v6)

- Teşhis telefonda, internetsiz yapılır: `app/src/main/assets/tarimkds_v6.tflite` (EfficientNetV2-B0, float16, 12 MB)
  ve sıcaklık ölçekleme kalibrasyonu `tarimkds_v6_kalibrasyon.json` (T=0,70).
- Sınıflar: Sağlıklı, Bakteriyel Leke, Erken Yanıklık, Geç Yanıklık, Yaprak Küfü, Septorya Yaprak Lekesi ve **Domates Değil**.
  Domates Değil çıkan fotoğraf uygulamada reddedilir (masa, toprak, eşya, başka bitkiler).
- Veri: PlantVillage (laboratuvar) + PlantDoc, Tomato-Village ve Bangladeş tarla fotoğrafları; Domates Değil için COCO val2017,
  DTD dokuları, PlantDoc'un domates dışı bitkileri ve PlantVillage biber/patates. Veri setleri depoda yoktur.
- Eğitim: `egitim/model_egitimi_v6_yalniz_domates.ipynb` (Google Colab). Önceki sürüm: `egitim/model_egitimi_v5_tarla.ipynb`.
- Analizde en fazla 5 fotoğraf birlikte değerlendirilir; karanlık veya bulanık fotoğraflarda uyarı verilir.

| Test kümesi | v5 doğruluk | v6 doğruluk |
|---|---|---|
| Laboratuvar (PlantVillage, n=1403) | %98,8 | %99,7 |
| Tarla: PlantDoc (n=49) | %67,3 | %63,3 |
| Tarla: hepsi (n=351) | %90,0 | %92,3 |

| Domates olmayan fotoğraf | v5 reddetme | v6 reddetme |
|---|---|---|
| COCO günlük sahneler (n=450) | %47,1 | %100 |
| DTD yüzey dokuları (n=450) | %47,3 | %100 |
| PlantVillage biber/patates (n=450) | %8,2 | %99,1 |
| PlantDoc diğer bitkiler (n=167) | %18,0 | %92,8 |
| Hepsi (n=1517) | %32,4 | %99,0 |

v5'in reddetmesi uygulamadaki kuralla ölçülmüştür (en yüksek olasılık %45'in altı). Grafikler ve raporlar: `egitim/ciktilar_v6/`.

## Sunucuyu çalıştırma

```powershell
cd sunucu
py -m pip install fastapi uvicorn python-multipart requests
py -m uvicorn main:app --host 0.0.0.0 --port 8000
```

Telefondan bağlanmak için `--host 0.0.0.0` gerekir; telefonda sunucu adresi olarak bilgisayarın Wi-Fi/Ethernet IP'si yazılır (örn. `http://192.168.1.4:8000`).

(`requirements.txt` eğitim defterlerinin kütüphanelerini de içerir.)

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
- E-posta ücretsiz Brevo HTTP API'siyle gönderilir (günde 300 e-posta, 443 portu kullandığı için e-posta
  portlarını engelleyen ağlarda da çalışır). Ayar `sunucu/veri/eposta_ayar.txt` dosyasında (depoya konmaz):

  ```
  TARIMKDS_BREVO_ANAHTAR=xkeysib-...
  TARIMKDS_EPOSTA_GONDEREN=brevo.hesabindaki.adres@gmail.com
  ```

- Her gönderim denemesi `sunucu/veri/eposta_gunlugu.txt` dosyasına yazılır (anahtar/şifre yazılmaz).
- Ayar yapılmamışsa kod e-postayla gitmez, sunucunun konsoluna `[ŞİFRE SIFIRLAMA] ... kod: 123456`
  olarak yazılır (yalnızca yerel deneme için).

## Uygulamayı emülatörde çalıştırma

Projeyi Android Studio ile açıp çalıştırın. Emülatörden sunucuya erişmek için (emülatör her açıldığında bir kez):

```powershell
adb reverse tcp:8000 tcp:8000
```

Uygulamada sunucu adresi: `http://127.0.0.1:8000`
