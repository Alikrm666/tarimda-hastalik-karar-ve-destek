"""Kullanıcı hesapları ve kullanıcıya özel analiz geçmişi.

Bu modül sunucuya üç şey ekler:
  1. Kayıt / giriş / çıkış (e-posta + şifre). Şifre açık halde saklanmaz;
     her kullanıcı için rastgele bir "tuz" ile scrypt özeti tutulur.
  2. Oturum anahtarı (token). Giriş yapan telefona rastgele bir anahtar verilir;
     telefon sonraki isteklerde bunu "Authorization: Bearer <anahtar>" başlığıyla
     gönderir. Veritabanında anahtarın kendisi değil SHA-256 özeti durur.
  3. Analiz geçmişi. Her kayıt bir kullanıcıya aittir; kimse başkasının kaydını
     göremez. Telefon değiştiren kullanıcı giriş yapınca geçmişi buradan iner.

Veriler sunucu klasöründeki "veri" klasöründe tutulur:
  veri/hesaplar.db         SQLite veritabanı (kullanicilar, oturumlar, analizler)
  veri/fotolar/<kullanıcı> Analizlerin küçük fotoğrafları

Şifre sıfırlama: kullanıcı e-postasını yazar, sunucu 6 haneli bir kod üretip
e-postayla gönderir. Önce Brevo HTTP API'si (ücretsiz, DOMATES_BREVO_ANAHTAR +
DOMATES_EPOSTA_GONDEREN), o yoksa Gmail SMTP + uygulama şifresi denenir. Kod 15 dakika
geçerlidir ve en çok 5 kez denenebilir. E-posta ayarları koda gömülmez, sunucuyu
başlatan bilgisayarın ortam değişkenlerinden okunur. Ayar
yapılmamışsa kod sunucunun konsoluna yazılır (yalnızca yerel deneme için).
"""
import hashlib
import hmac
import logging
import os
import re
import secrets
import smtplib
import sqlite3
import ssl
import time

import requests
from contextlib import contextmanager
from email.message import EmailMessage
from typing import Optional

from fastapi import APIRouter, BackgroundTasks, Depends, File, Form, Header, HTTPException, UploadFile
from fastapi.responses import FileResponse
from pydantic import BaseModel

VERI_KLASORU = os.environ.get("DOMATES_VERI", os.path.join(os.path.dirname(os.path.abspath(__file__)), "veri"))
DB_YOLU = os.path.join(VERI_KLASORU, "hesaplar.db")
FOTO_KLASORU = os.path.join(VERI_KLASORU, "fotolar")

EN_KISA_SIFRE = 6
EN_BUYUK_FOTO = 2 * 1024 * 1024  # 2 MB; telefon zaten küçültülmüş fotoğraf gönderir
# Aynı e-posta için 5 dakikada en çok 5 hatalı giriş denemesi (şifre tahmin etmeyi zorlaştırır)
DENEME_SINIRI = 5
DENEME_SURESI = 5 * 60

_EPOSTA = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")
_KIMLIK = re.compile(r"^[0-9a-fA-F-]{8,64}$")
_hatali_denemeler: dict = {}

# Şifre sıfırlama kodu
KOD_SURESI = 15 * 60           # kod 15 dakika geçerli
KOD_DENEME_SINIRI = 5          # bir kod en çok 5 kez yanlış girilebilir
KOD_BEKLEME = 60               # aynı e-postaya en erken 60 saniyede bir yeni kod
KOD_SAATLIK_SINIR = 5          # aynı e-postaya saatte en çok 5 kod
_kod_istekleri: dict = {}

log = logging.getLogger("hesap")

router = APIRouter()


# ---------- Veritabanı ----------

@contextmanager
def baglanti():
    """Her istek kendi bağlantısını açar; hata olursa değişiklikler geri alınır."""
    db = sqlite3.connect(DB_YOLU, timeout=10)
    db.row_factory = sqlite3.Row
    db.execute("PRAGMA foreign_keys = ON")
    try:
        yield db
        db.commit()
    except Exception:
        db.rollback()
        raise
    finally:
        db.close()


def veritabanini_hazirla():
    os.makedirs(FOTO_KLASORU, exist_ok=True)
    with baglanti() as db:
        db.executescript(
            """
            CREATE TABLE IF NOT EXISTS kullanicilar (
                id          INTEGER PRIMARY KEY AUTOINCREMENT,
                ad          TEXT NOT NULL,
                eposta      TEXT NOT NULL UNIQUE,
                sifre_ozeti TEXT NOT NULL,
                tuz         TEXT NOT NULL,
                olusturma   INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS oturumlar (
                anahtar_ozeti TEXT PRIMARY KEY,
                kullanici_id  INTEGER NOT NULL REFERENCES kullanicilar(id) ON DELETE CASCADE,
                olusturma     INTEGER NOT NULL
            );
            CREATE TABLE IF NOT EXISTS analizler (
                kullanici_id   INTEGER NOT NULL REFERENCES kullanicilar(id) ON DELETE CASCADE,
                kimlik         TEXT NOT NULL,
                tarih          INTEGER NOT NULL,
                hastalik       TEXT NOT NULL,
                guven_yuzde    REAL,
                sicaklik_c     REAL,
                nem_yuzde      REAL,
                oneri          TEXT NOT NULL DEFAULT '',
                konum_metni    TEXT,
                enlem          REAL,
                boylam         REAL,
                kullanici_notu TEXT,
                foto_var       INTEGER NOT NULL DEFAULT 0,
                guncelleme     INTEGER NOT NULL,
                PRIMARY KEY (kullanici_id, kimlik)
            );
            CREATE TABLE IF NOT EXISTS sifre_sifirlama (
                kullanici_id  INTEGER PRIMARY KEY REFERENCES kullanicilar(id) ON DELETE CASCADE,
                kod_ozeti     TEXT NOT NULL,
                tuz           TEXT NOT NULL,
                son_gecerlilik INTEGER NOT NULL,
                hatali_deneme INTEGER NOT NULL DEFAULT 0
            );
            """
        )


veritabanini_hazirla()


# ---------- Şifre ve oturum ----------

def sifre_ozeti(sifre: str, tuz: bytes) -> str:
    """scrypt: kasıtlı olarak yavaş ve bellek isteyen bir özet; çalınan veritabanından şifre bulmayı zorlaştırır."""
    return hashlib.scrypt(sifre.encode("utf-8"), salt=tuz, n=2 ** 14, r=8, p=1, dklen=32).hex()


def _anahtar_ozeti(anahtar: str) -> str:
    return hashlib.sha256(anahtar.encode("utf-8")).hexdigest()


def _oturum_ac(db, kullanici_id: int) -> str:
    anahtar = secrets.token_urlsafe(32)
    db.execute(
        "INSERT INTO oturumlar (anahtar_ozeti, kullanici_id, olusturma) VALUES (?, ?, ?)",
        (_anahtar_ozeti(anahtar), kullanici_id, int(time.time())),
    )
    return anahtar


def _anahtari_al(authorization: Optional[str]) -> str:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=401, detail="Giriş yapmanız gerekiyor.")
    return authorization[7:].strip()


def giris_yapan(authorization: Optional[str] = Header(None)) -> sqlite3.Row:
    """Korumalı uçların bağımlılığı: geçerli oturum yoksa 401 döner."""
    anahtar = _anahtari_al(authorization)
    with baglanti() as db:
        satir = db.execute(
            "SELECT k.id, k.ad, k.eposta FROM oturumlar o JOIN kullanicilar k ON k.id = o.kullanici_id "
            "WHERE o.anahtar_ozeti = ?",
            (_anahtar_ozeti(anahtar),),
        ).fetchone()
    if satir is None:
        raise HTTPException(status_code=401, detail="Oturum geçersiz. Yeniden giriş yapın.")
    return satir


def _kullanici_json(satir) -> dict:
    return {"id": satir["id"], "ad": satir["ad"], "eposta": satir["eposta"]}


def _deneme_kontrol(eposta: str):
    simdi = time.time()
    liste = [t for t in _hatali_denemeler.get(eposta, []) if simdi - t < DENEME_SURESI]
    _hatali_denemeler[eposta] = liste
    if len(liste) >= DENEME_SINIRI:
        raise HTTPException(status_code=429, detail="Çok fazla hatalı deneme. Birkaç dakika sonra tekrar deneyin.")


# ---------- Hesap uçları ----------

class KayitIstegi(BaseModel):
    ad: str
    eposta: str
    sifre: str


class GirisIstegi(BaseModel):
    eposta: str
    sifre: str


@router.post("/hesap/kayit", status_code=201)
def kayit(istek: KayitIstegi):
    ad = istek.ad.strip()
    eposta = istek.eposta.strip().lower()
    if not ad or len(ad) > 60:
        raise HTTPException(status_code=400, detail="Adınızı yazın.")
    if not _EPOSTA.match(eposta) or len(eposta) > 120:
        raise HTTPException(status_code=400, detail="Geçerli bir e-posta adresi yazın.")
    if len(istek.sifre) < EN_KISA_SIFRE or len(istek.sifre) > 128:
        raise HTTPException(status_code=400, detail=f"Şifre en az {EN_KISA_SIFRE} karakter olmalı.")
    tuz = secrets.token_bytes(16)
    with baglanti() as db:
        try:
            imlec = db.execute(
                "INSERT INTO kullanicilar (ad, eposta, sifre_ozeti, tuz, olusturma) VALUES (?, ?, ?, ?, ?)",
                (ad, eposta, sifre_ozeti(istek.sifre, tuz), tuz.hex(), int(time.time())),
            )
        except sqlite3.IntegrityError:
            raise HTTPException(status_code=409, detail="Bu e-posta ile zaten bir hesap var. Giriş yapın.")
        kullanici_id = imlec.lastrowid
        anahtar = _oturum_ac(db, kullanici_id)
    return {"anahtar": anahtar, "kullanici": {"id": kullanici_id, "ad": ad, "eposta": eposta}}


@router.post("/hesap/giris")
def giris(istek: GirisIstegi):
    eposta = istek.eposta.strip().lower()
    _deneme_kontrol(eposta)
    with baglanti() as db:
        satir = db.execute("SELECT * FROM kullanicilar WHERE eposta = ?", (eposta,)).fetchone()
        # Hesap yoksa da özet hesaplanır: yanıt süresinden hesabın var olup olmadığı anlaşılmasın
        tuz = bytes.fromhex(satir["tuz"]) if satir else b"0" * 16
        ozet = sifre_ozeti(istek.sifre[:128], tuz)
        if satir is None or not hmac.compare_digest(ozet, satir["sifre_ozeti"]):
            _hatali_denemeler.setdefault(eposta, []).append(time.time())
            raise HTTPException(status_code=401, detail="E-posta veya şifre hatalı.")
        _hatali_denemeler.pop(eposta, None)
        anahtar = _oturum_ac(db, satir["id"])
    return {"anahtar": anahtar, "kullanici": _kullanici_json(satir)}


@router.post("/hesap/cikis", status_code=204)
def cikis(authorization: Optional[str] = Header(None)):
    anahtar = _anahtari_al(authorization)
    with baglanti() as db:
        db.execute("DELETE FROM oturumlar WHERE anahtar_ozeti = ?", (_anahtar_ozeti(anahtar),))


@router.get("/hesap/ben")
def ben(kullanici=Depends(giris_yapan)):
    return _kullanici_json(kullanici)


# ---------- Şifre sıfırlama ----------

class KodIstegi(BaseModel):
    eposta: str


class SifirlamaIstegi(BaseModel):
    eposta: str
    kod: str
    yeni_sifre: str


def _kod_ozeti(kod: str, tuz: bytes) -> str:
    return hashlib.sha256(tuz + kod.encode("utf-8")).hexdigest()


AYAR_DOSYASI = os.path.join(VERI_KLASORU, "eposta_ayar.txt")


def _ayar(ad: str, varsayilan: str = "") -> str:
    """E-posta ayarını önce veri/eposta_ayar.txt dosyasından (AD=değer satırları), yoksa ortam
    değişkeninden okur. Dosya her gönderimde okunur: değiştirince sunucuyu yeniden başlatmak gerekmez.
    veri/ klasörü depoya konmadığı için anahtar GitHub'a gitmez."""
    try:
        with open(AYAR_DOSYASI, encoding="utf-8-sig") as f:
            for satir in f:
                anahtar, esit, deger = satir.partition("=")
                deger = deger.strip().strip('"')
                if esit and anahtar.strip() == ad and deger and "BURAYA" not in deger:
                    return deger
    except OSError:
        pass
    return os.environ.get(ad, varsayilan).strip()


def _brevo_ayarli() -> bool:
    return bool(_ayar("DOMATES_BREVO_ANAHTAR") and _ayar("DOMATES_EPOSTA_GONDEREN"))


def _smtp_ayarli() -> bool:
    return bool(_ayar("DOMATES_SMTP_KULLANICI") and _ayar("DOMATES_SMTP_SIFRE"))


def eposta_ayarli() -> bool:
    return _brevo_ayarli() or _smtp_ayarli()


def _kod_metni(ad: str, kod: str) -> str:
    return (
        f"Merhaba {ad},\n\n"
        f"Şifrenizi sıfırlamak için uygulamaya şu kodu yazın:\n\n    {kod}\n\n"
        f"Kod {KOD_SURESI // 60} dakika geçerlidir.\n"
        "Bu isteği siz yapmadıysanız bu e-postayı dikkate almayın; şifreniz değişmez.\n"
    )


def _brevo_ile_gonder(eposta: str, ad: str, kod: str):
    """Brevo (ücretsiz plan, günde 300 e-posta) HTTP API'si ile gönderir.

    Normal web bağlantısı (HTTPS, 443) kullandığı için e-posta portlarını (465/587)
    engelleyen ağlarda da çalışır. Anahtar ortam değişkeninden okunur, koda gömülmez.
    """
    gonderen = _ayar("DOMATES_EPOSTA_GONDEREN").strip()
    if _ayar("DOMATES_BREVO_ANAHTAR").startswith("xsmtpsib-"):
        _gunluk("E-posta GÖNDERİLEMEDİ (Brevo): dosyadaki anahtar bir SMTP anahtarı (xsmtpsib-). "
                "Brevo'da 'SMTP & API > API Keys' sekmesinden xkeysib- ile başlayan API anahtarı gerekli.")
        return
    try:
        yanit = requests.post(
            "https://api.brevo.com/v3/smtp/email",
            headers={"api-key": _ayar("DOMATES_BREVO_ANAHTAR").strip(), "accept": "application/json"},
            json={
                "sender": {"name": "Tarım Hastalık Karar Destek", "email": gonderen},
                "to": [{"email": eposta, "name": ad}],
                "subject": f"Şifre sıfırlama kodunuz: {kod}",
                "textContent": _kod_metni(ad, kod),
            },
            timeout=20,
        )
        if yanit.status_code in (200, 201, 202):
            _gunluk(f"Kod e-postası gönderildi (Brevo): {gonderen} -> {eposta}")
        else:
            # Brevo hata nedenini JSON olarak verir (ör. gönderen adres doğrulanmamış, anahtar geçersiz)
            _gunluk(f"E-posta GÖNDERİLEMEDİ (Brevo {yanit.status_code}): {gonderen} -> {eposta}: {yanit.text[:300]}")
    except Exception as e:
        _gunluk(f"E-posta GÖNDERİLEMEDİ (Brevo bağlantısı): {gonderen} -> {eposta}: {e!r}")


def _gunluk(metin: str):
    """Şifre sıfırlama olaylarını konsola ve veri/eposta_gunlugu.txt dosyasına yazar.
    Uygulama şifresi hiçbir zaman yazılmaz."""
    satir = f"{time.strftime('%Y-%m-%d %H:%M:%S')} [ŞİFRE SIFIRLAMA] {metin}"
    print(satir, flush=True)
    try:
        with open(os.path.join(VERI_KLASORU, "eposta_gunlugu.txt"), "a", encoding="utf-8") as f:
            f.write(satir + "\n")
    except OSError:
        pass


def _kod_epostasi_gonder(eposta: str, ad: str, kod: str):
    """Kodu e-postayla gönderir. Yanıtı geciktirmesin diye arka planda çalışır."""
    if _brevo_ayarli():
        _brevo_ile_gonder(eposta, ad, kod)
        return
    if not _smtp_ayarli():
        # Yerel deneme: e-posta ayarı yoksa kod yalnızca sunucu konsoluna yazılır
        _gunluk(
            f"E-posta ayarı yok (ayar dosyası {'var' if os.path.exists(AYAR_DOSYASI) else 'YOK'}, DOMATES_BREVO_ANAHTAR={'var' if _ayar('DOMATES_BREVO_ANAHTAR') else 'YOK'}, DOMATES_SMTP_KULLANICI={'var' if os.environ.get('DOMATES_SMTP_KULLANICI') else 'YOK'}, "
            f"DOMATES_SMTP_SIFRE={'var' if os.environ.get('DOMATES_SMTP_SIFRE') else 'YOK'}). {eposta} için kod: {kod}"
        )
        return
    kullanici = _ayar("DOMATES_SMTP_KULLANICI")
    sifre = _ayar("DOMATES_SMTP_SIFRE").replace(" ", "")  # Gmail uygulama şifresi boşluklu kopyalanabilir
    sunucu = _ayar("DOMATES_SMTP_SUNUCU", "smtp.gmail.com")
    port = int(_ayar("DOMATES_SMTP_PORT", "465"))
    mesaj = EmailMessage()
    mesaj["Subject"] = f"Şifre sıfırlama kodunuz: {kod}"
    mesaj["From"] = f"Tarım Hastalık Karar Destek <{kullanici}>"
    mesaj["To"] = eposta
    mesaj.set_content(_kod_metni(ad, kod))
    # Önce ayarlı port denenir; bağlantı kurulamazsa diğer Gmail portu (465 SSL <-> 587 STARTTLS).
    # Bazı ağlar ve antivirüs "posta kalkanları" portlardan birini kesebiliyor.
    portlar = [port] + [p for p in (465, 587) if p != port]
    hatalar = []
    for p in portlar:
        try:
            baglam = ssl.create_default_context()
            if p == 465:
                with smtplib.SMTP_SSL(sunucu, p, context=baglam, timeout=20) as smtp:
                    smtp.login(kullanici, sifre)
                    smtp.send_message(mesaj)
            else:
                with smtplib.SMTP(sunucu, p, timeout=20) as smtp:
                    smtp.ehlo()
                    smtp.starttls(context=baglam)
                    smtp.ehlo()
                    smtp.login(kullanici, sifre)
                    smtp.send_message(mesaj)
            _gunluk(f"Kod e-postası gönderildi: {kullanici} -> {eposta} ({sunucu}:{p})")
            return
        except smtplib.SMTPAuthenticationError as e:
            # Şifre yanlışsa diğer portu denemenin anlamı yok
            hatalar.append(f"{p}: {e!r}")
            break
        except Exception as e:  # e-posta hatası sunucuyu durdurmasın; günlüğe yazılır
            hatalar.append(f"{p}: {e!r}")
    _gunluk(f"E-posta GÖNDERİLEMEDİ: {kullanici} -> {eposta} ({sunucu}, şifre {len(sifre)} karakter): "
            + " | ".join(hatalar))


def _kod_istek_kontrol(eposta: str):
    simdi = time.time()
    liste = [t for t in _kod_istekleri.get(eposta, []) if simdi - t < 3600]
    _kod_istekleri[eposta] = liste
    if liste and simdi - liste[-1] < KOD_BEKLEME:
        kalan = int(KOD_BEKLEME - (simdi - liste[-1])) + 1
        raise HTTPException(status_code=429, detail=f"Yeni kod için {kalan} saniye bekleyin.")
    if len(liste) >= KOD_SAATLIK_SINIR:
        raise HTTPException(status_code=429, detail="Çok fazla kod istendi. Bir saat sonra tekrar deneyin.")
    liste.append(simdi)


@router.post("/hesap/sifre-unuttum")
def sifre_unuttum(istek: KodIstegi, arka_plan: BackgroundTasks):
    """E-postaya 6 haneli kod gönderir.

    Hesap olsun olmasın aynı yanıt döner: böylece bu uçla hangi e-postaların
    kayıtlı olduğu öğrenilemez.
    """
    eposta = istek.eposta.strip().lower()
    if not _EPOSTA.match(eposta) or len(eposta) > 120:
        raise HTTPException(status_code=400, detail="Geçerli bir e-posta adresi yazın.")
    _kod_istek_kontrol(eposta)
    with baglanti() as db:
        satir = db.execute("SELECT id, ad FROM kullanicilar WHERE eposta = ?", (eposta,)).fetchone()
        if satir is not None:
            kod = f"{secrets.randbelow(10 ** 6):06d}"
            tuz = secrets.token_bytes(16)
            db.execute(
                "INSERT INTO sifre_sifirlama (kullanici_id, kod_ozeti, tuz, son_gecerlilik, hatali_deneme) "
                "VALUES (?, ?, ?, ?, 0) ON CONFLICT (kullanici_id) DO UPDATE SET "
                "kod_ozeti = excluded.kod_ozeti, tuz = excluded.tuz, "
                "son_gecerlilik = excluded.son_gecerlilik, hatali_deneme = 0",
                (satir["id"], _kod_ozeti(kod, tuz), tuz.hex(), int(time.time()) + KOD_SURESI),
            )
            arka_plan.add_task(_kod_epostasi_gonder, eposta, satir["ad"], kod)
    return {
        "mesaj": "Bu e-postayla bir hesap varsa sıfırlama kodu gönderildi. Gelen kutunuzu ve istenmeyen "
                 "(spam) klasörünü kontrol edin.",
        "sure_dakika": KOD_SURESI // 60,
    }


@router.post("/hesap/sifre-sifirla")
def sifre_sifirla(istek: SifirlamaIstegi):
    """Kod doğruysa şifreyi değiştirir, eski oturumları kapatır ve yeni oturum açar."""
    eposta = istek.eposta.strip().lower()
    kod = istek.kod.strip()
    if len(istek.yeni_sifre) < EN_KISA_SIFRE or len(istek.yeni_sifre) > 128:
        raise HTTPException(status_code=400, detail=f"Yeni şifre en az {EN_KISA_SIFRE} karakter olmalı.")
    gecersiz = HTTPException(status_code=400, detail="Kod hatalı veya süresi dolmuş. Yeni kod isteyin.")
    with baglanti() as db:
        satir = db.execute(
            "SELECT k.id, k.ad, k.eposta, s.kod_ozeti, s.tuz, s.son_gecerlilik, s.hatali_deneme "
            "FROM kullanicilar k JOIN sifre_sifirlama s ON s.kullanici_id = k.id WHERE k.eposta = ?",
            (eposta,),
        ).fetchone()
        if satir is None or not re.fullmatch(r"\d{6}", kod):
            raise gecersiz
        if satir["son_gecerlilik"] < time.time() or satir["hatali_deneme"] >= KOD_DENEME_SINIRI:
            db.execute("DELETE FROM sifre_sifirlama WHERE kullanici_id = ?", (satir["id"],))
            raise gecersiz
        if not hmac.compare_digest(_kod_ozeti(kod, bytes.fromhex(satir["tuz"])), satir["kod_ozeti"]):
            kalan = KOD_DENEME_SINIRI - satir["hatali_deneme"] - 1
            if kalan <= 0:
                db.execute("DELETE FROM sifre_sifirlama WHERE kullanici_id = ?", (satir["id"],))
                detay = "Kod çok kez yanlış girildi. Yeni kod isteyin."
            else:
                db.execute(
                    "UPDATE sifre_sifirlama SET hatali_deneme = hatali_deneme + 1 WHERE kullanici_id = ?",
                    (satir["id"],),
                )
                detay = f"Kod hatalı. {kalan} deneme hakkınız kaldı."
            # Hata yükseltilirse değişiklik geri alınır; sayacı kalıcı yapmak için önce kaydet
            db.commit()
            raise HTTPException(status_code=400, detail=detay)
        tuz = secrets.token_bytes(16)
        db.execute(
            "UPDATE kullanicilar SET sifre_ozeti = ?, tuz = ? WHERE id = ?",
            (sifre_ozeti(istek.yeni_sifre, tuz), tuz.hex(), satir["id"]),
        )
        db.execute("DELETE FROM sifre_sifirlama WHERE kullanici_id = ?", (satir["id"],))
        # Şifre değişti: başka telefonlardaki eski oturumlar kapanır
        db.execute("DELETE FROM oturumlar WHERE kullanici_id = ?", (satir["id"],))
        anahtar = _oturum_ac(db, satir["id"])
    _hatali_denemeler.pop(eposta, None)
    return {"anahtar": anahtar, "kullanici": _kullanici_json(satir)}


# ---------- Geçmiş uçları ----------

def _kimlik_kontrol(kimlik: str) -> str:
    # Kimlik dosya adında da kullanıldığı için yalnızca UUID biçimi kabul edilir
    if not _KIMLIK.match(kimlik):
        raise HTTPException(status_code=400, detail="Geçersiz kayıt kimliği.")
    return kimlik.lower()


def _foto_yolu(kullanici_id: int, kimlik: str) -> str:
    return os.path.join(FOTO_KLASORU, str(kullanici_id), f"{kimlik}.jpg")


def _kayit_json(s) -> dict:
    return {
        "kimlik": s["kimlik"],
        "tarih": s["tarih"],
        "hastalik": s["hastalik"],
        "guven_yuzde": s["guven_yuzde"],
        "sicaklik_c": s["sicaklik_c"],
        "nem_yuzde": s["nem_yuzde"],
        "oneri": s["oneri"],
        "konum_metni": s["konum_metni"],
        "enlem": s["enlem"],
        "boylam": s["boylam"],
        "kullanici_notu": s["kullanici_notu"],
        "foto_var": bool(s["foto_var"]),
    }


@router.get("/gecmis/")
def gecmis_listele(kullanici=Depends(giris_yapan)):
    with baglanti() as db:
        satirlar = db.execute(
            "SELECT * FROM analizler WHERE kullanici_id = ? ORDER BY tarih DESC", (kullanici["id"],)
        ).fetchall()
    return {"kayitlar": [_kayit_json(s) for s in satirlar]}


@router.post("/gecmis/")
def gecmis_kaydet(
    kimlik: str = Form(...),
    tarih: int = Form(...),
    hastalik: str = Form(...),
    guven_yuzde: Optional[float] = Form(None),
    sicaklik_c: Optional[float] = Form(None),
    nem_yuzde: Optional[float] = Form(None),
    oneri: str = Form(""),
    konum_metni: Optional[str] = Form(None),
    enlem: Optional[float] = Form(None),
    boylam: Optional[float] = Form(None),
    kullanici_notu: Optional[str] = Form(None),
    foto: Optional[UploadFile] = File(None),
    kullanici=Depends(giris_yapan),
):
    """Kaydı ekler; aynı kimlikle daha önce yüklendiyse günceller (ör. not değişti).

    Aynı kayıt iki kez gönderilse bile tek satır oluşur; bağlantı koptuğunda
    telefonun yeniden denemesi bu sayede güvenlidir.
    """
    kimlik = _kimlik_kontrol(kimlik)
    foto_baytlari = None
    if foto is not None:
        foto_baytlari = foto.file.read(EN_BUYUK_FOTO + 1)
        if len(foto_baytlari) > EN_BUYUK_FOTO:
            raise HTTPException(status_code=413, detail="Fotoğraf çok büyük.")
    with baglanti() as db:
        db.execute(
            """
            INSERT INTO analizler (kullanici_id, kimlik, tarih, hastalik, guven_yuzde, sicaklik_c, nem_yuzde,
                                   oneri, konum_metni, enlem, boylam, kullanici_notu, foto_var, guncelleme)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (kullanici_id, kimlik) DO UPDATE SET
                tarih = excluded.tarih, hastalik = excluded.hastalik, guven_yuzde = excluded.guven_yuzde,
                sicaklik_c = excluded.sicaklik_c, nem_yuzde = excluded.nem_yuzde, oneri = excluded.oneri,
                konum_metni = excluded.konum_metni, enlem = excluded.enlem, boylam = excluded.boylam,
                kullanici_notu = excluded.kullanici_notu,
                foto_var = MAX(analizler.foto_var, excluded.foto_var),
                guncelleme = excluded.guncelleme
            """,
            (
                kullanici["id"], kimlik, tarih, hastalik[:60], guven_yuzde, sicaklik_c, nem_yuzde,
                oneri[:2000], (konum_metni or None), enlem, boylam,
                ((kullanici_notu or "").strip()[:300] or None),
                1 if foto_baytlari else 0, int(time.time()),
            ),
        )
        if foto_baytlari:
            yol = _foto_yolu(kullanici["id"], kimlik)
            os.makedirs(os.path.dirname(yol), exist_ok=True)
            with open(yol, "wb") as f:
                f.write(foto_baytlari)
    return {"kimlik": kimlik}


@router.get("/gecmis/{kimlik}/foto")
def gecmis_foto(kimlik: str, kullanici=Depends(giris_yapan)):
    yol = _foto_yolu(kullanici["id"], _kimlik_kontrol(kimlik))
    if not os.path.exists(yol):
        raise HTTPException(status_code=404, detail="Fotoğraf yok.")
    return FileResponse(yol, media_type="image/jpeg")


@router.delete("/gecmis/{kimlik}", status_code=204)
def gecmis_sil(kimlik: str, kullanici=Depends(giris_yapan)):
    kimlik = _kimlik_kontrol(kimlik)
    with baglanti() as db:
        db.execute("DELETE FROM analizler WHERE kullanici_id = ? AND kimlik = ?", (kullanici["id"], kimlik))
    yol = _foto_yolu(kullanici["id"], kimlik)
    if os.path.exists(yol):
        os.remove(yol)


@router.delete("/gecmis/", status_code=204)
def gecmis_temizle(kullanici=Depends(giris_yapan)):
    with baglanti() as db:
        db.execute("DELETE FROM analizler WHERE kullanici_id = ?", (kullanici["id"],))
    klasor = os.path.join(FOTO_KLASORU, str(kullanici["id"]))
    if os.path.isdir(klasor):
        for ad in os.listdir(klasor):
            os.remove(os.path.join(klasor, ad))
