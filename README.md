# vwHA Telefon — integracja 0.4.3

Własna integracja Home Assistant korzystająca z oficjalnej aplikacji Volkswagen.
Aplikacja VW i most API działają na tym samym telefonie, a HA łączy się przez Wi‑Fi.
CasaOS, emulator i komputer po uruchomieniu mostu nie uczestniczą w przekazywaniu danych.

**Prototyp:** odczyty sprawdzono na Xiaomi Mi Note 10 Lite, Android 12, VW 4.10.1
w języku polskim. Zapis limitu został sprawdzony przez zmianę 100% → 90% → 100% i ponowny
odczyt ustawień oficjalnej aplikacji. Zapis pozostał na 100%. Nie jest to
niezależny pomiar fizycznego sterownika auta. Sterowanie klimatyzacją i zmianą
temperatury nadal wymaga potwierdzenia na urządzeniu; dry-run nie wysyła zmian.

Poprawka potwierdzania zapisu w 0.4.3 wymaga integracji i aplikacji telefonu
0.4.3. Token i konfiguracja połączenia pozostają bez zmian.

## Funkcje w Home Assistant

| Encja | Funkcja |
|---|---|
| Akumulator, zasięg | Aktualny procent baterii i zasięg w km |
| Przebieg | „Całkowity odcinek” z raportu pojazdu |
| Pozostałe ładowanie | Minuty do zakończenia i moc w kW |
| Przyrost zasięgu | km/h podczas ładowania |
| Ładowanie, zamki | Odczyt stanu, bez sterowania zamkami |
| **Odczytaj teraz** | Ręczny pełny odczyt, niezależnie od interwału |
| **Ostatni udany odczyt** | Data i czas ostatniego udanego odczytu z aplikacji VW |
| **Ładowanie do** | Suwak 50–100%, co 10 punktów procentowych |
| **Klimatyzacja** | Włącz/wyłącz, temperatura 16–29,5°C, krok 0,5°C |

LO i HI nie są obecnie sterowane. Temperatura wewnętrzna nie jest zgadywana.
Pełny odczyt otwiera szczegóły ładowania, ustawienia, raport i klimatyzację,
a następnie wraca do przeglądu pojazdu. W aplikacji Android na testowym telefonie trwał około 9 s.
HA domyślnie odpytuje co 30 s. Interwał można zmienić w opcjach integracji
w zakresie 30–3600 s. Czas wykonania pełnego odczytu jest dodatkowy; operacje
na telefonie są wykonywane pojedynczo, bez nakładania odczytu na sterowanie. Podczas odczytu i komend nie obsługuj ręcznie aplikacji.

## Most na telefonie

Telefon wymaga Wi‑Fi dostępnego z HA, aplikacji Volkswagen z zalogowanym kontem,
debugowania USB i autoryzowanego komputera do pierwszego uruchomienia.
Na Xiaomi potrzebne jest także „Debugowanie USB (Ustawienia bezpieczeństwa)”.
Root, Termux i debugowanie ADB przez Wi‑Fi nie są potrzebne. Aplikacja używa
Android Accessibility do odczytu kontrolek i wykonywania żądanych gestów.
Włączenie tego szerokiego uprawnienia oraz wyjątku baterii wymaga zgody użytkownika.

Zainstaluj `vwHA-bridge-0.4.3.apk` na telefonie. Otwórz **vwHA Most**, włącz usługę
dostępności vwHA oraz pracę bez ograniczeń baterii. Na Xiaomi sprawdź także
systemowe uprawnienie Autostart. Token można pokazać i skopiować w aplikacji.

Alternatywnie rozpakuj paczkę `vwHA-phone-0.4.3.zip` na komputerze i wykonaj:

```sh
python3 scripts/install_android.py --adb /sciezka/do/adb --serial IDENTYFIKATOR_Z_ADB_DEVICES
```

Instalator instaluje APK, przenosi dotychczasowy token i identyfikator mostu
z wersji USB, jeśli istnieją. Prywatne dane nowej aplikacji pozostają w jej
wewnętrznym katalogu, a nie w pamięci współdzielonej. Komputer może zostać
odłączony. Token zachowaj prywatnie; przy instalacji z komputera jego kopia
pozostaje w lokalnym `secrets/api-token.txt`.

**Nowy most ma aplikację z ikoną, powiadomienie, odbiornik BOOT_COMPLETED oraz
usługę START_STICKY i alarm nadzorujący, który może wznowić proces.** API jest uruchamiane po starcie Androida i pierwszym
odblokowaniu. Obsługa dostępności wymaga jednorazowego zezwolenia użytkownika.
Na Xiaomi mogą być potrzebne również Autostart oraz bateria Bez ograniczeń.
Po systemowym Wymuś zatrzymanie trzeba ponownie otworzyć aplikację — Android
traktuje to jako świadomą decyzję użytkownika. Most nie omija PIN-u ani blokady
ekranu. Do odczytu potrzebny jest odblokowany telefon; znane podstrony VW są
automatycznie zamykane do przeglądu, a aplikacja VW może być otwierana w tle.
Test SIGKILL własnego procesu potwierdził samoczynny powrót API i dostępności
na docelowym Xiaomi, bez ponownego uruchamiania przez USB. Pełny restart telefonu
również potwierdził samoczynny start API i dostępności; po przywróceniu Wi‑Fi
API odpowiadało przez sieć. Token i identyfikator telefonu pozostały takie same.
Alarm jest niedokładny:
czas wznowienia zależy od planisty Androida. Sam wpis w manifeście nie jest
dowodem działania na każdym telefonie.

Testowe IP: `192.168.0.185:8129`, identyfikator ADB: `11324ab2`.
Dla własnego telefonu sprawdź jego adres i zarezerwuj go w DHCP routera.

## Instalacja integracji

Home Assistant: 2025.10 lub nowszy. Nie wymaga innej integracji VW ani YAML.

1. W HACS dodaj swoje publiczne repozytorium: **Custom repository → Integration**.
2. Zainstaluj **vwHA Telefon** i uruchom HA ponownie.
3. Ustawienia → Urządzenia i usługi → Dodaj integrację → **vwHA Telefon**.
4. Podaj IP telefonu, port `8129` i token pokazany przez aplikację vwHA Most
   (albo jego zachowaną kopię z `secrets/api-token.txt`).

Interwał zmienisz w opcjach integracji, bez ponownego wpisywania tokena.
Przycisk „Odczytaj teraz” i sensor „Ostatni udany odczyt” znajdziesz na urządzeniu.
Znacznik czasu nie przesuwa się po nieudanej lub pominiętej próbie; pozostaje
widoczny po utracie połączenia. W atrybutach jest także ostatnia próba i interwał.
Podczas sterowania ręczny odczyt zgłasza zajętość zamiast pozorować odświeżenie.
To czas odczytu ekranu aplikacji, nie potwierdzenie czasu raportu auta.

Adres i token można zmienić przez ponowną konfigurację integracji. Telefon ma
własny losowy identyfikator stabilny po restarcie i zmianie IP.

Ręcznie: skopiuj `custom_components/vwha_phone` do katalogu `custom_components`
w konfiguracji HA i zrestartuj HA. Archiwum `vwha_phone.zip` ma pliki bez katalogu
nadrzędnego — rozpakuj je do `<config HA>/custom_components/vwha_phone`.

Nie odpytuj równolegle telefonu przez kilka integracji. Plik
`config/home-assistant.yaml` jest alternatywą REST, a nie wymaganą konfiguracją.
Instalacja na docelowym HA pozostaje do przetestowania.

## Panel WWW i invalid_token

Otwórz `http://ADRES_TELEFONU:8129/` i wpisz token. Panel ma odczyt danych,
ustawienie limitu i kontrolki klimatyzacji. Nie zapisuje tokena w cookie,
localStorage ani URL. Token pozostaje w polu do zamknięcia strony.

Otwarcie endpointu API w pasku przeglądarki daje `{"error":"invalid_token"}`,
ponieważ API wymaga nagłówka **X-Token**. Do ręcznej obsługi używaj strony głównej
panelu. Token nie jest hasłem konta Volkswagen.

## Komendy i potwierdzanie

Komendy mają własne identyfikatory i są wykonywane pojedynczo. Ostatnie 128
żądań jest zapisanych na telefonie. Powtórzenie zachowanego identyfikatora zwraca
wynik bez ponownego wykonania; po restarcie niedokończone komendy nie są odtwarzane.

Limit jest odczytywany przed zmianą, sprawdzany po przesunięciu suwaka i dopiero
wtedy zapisywany. Następnie ustawienia są ponownie otwierane do weryfikacji.
Niezgodność zatrzymuje zapis. Starej niezapisanej zmiany użytkownika nie zapisujemy.

**Skala temperatury może wysyłać zmianę do auta od razu, nawet przy wyłączonej
klimatyzacji.** Duża różnica wymaga wielu kroków, odczytujemy wynik każdego.
Może to zużywać budżet zapytań VW. Nie powtarzamy automatycznie niepotwierdzonego
polecenia z nowym identyfikatorem. Po błędzie sprawdź oficjalną aplikację.

`app_confirmed` oznacza zgodny odczyt w aplikacji, nie niezależne potwierdzenie
fizycznego stanu auta. `unknown` i `unknown_after_restart` wymagają sprawdzenia.
Nie są jeszcze rozpoznawane wszystkie komunikaty odmowy backendu VW.
Brak odczytu nie jest zamieniany na 0%, wyłączoną klimatyzację ani zamknięte zamki.

## Wgranie na GitHub

1. Rozpakuj `vwHA-source-0.4.3.zip` i wgraj zawartość do własnego repozytorium.
   Uwzględnij ukryty katalog `.github` i plik `.gitignore`.
2. Utwórz i wypchnij tag **v0.4.3**. Workflow **Release** zbuduje most i opublikuje
   wydanie z `vwha_phone.zip`, paczką telefonu i źródłami.
3. Workflow sam odczyta nazwę repozytorium i uzupełni adresy dokumentacji,
   zgłoszeń błędów i właściciela w manifestach paczek wydania.

Lokalne adresy `OWNER/REPOSITORY` w manifeście są miejscem na własne repozytorium.
Do ręcznej konfiguracji i przygotowania paczek:

```sh
python3 scripts/configure_repository.py --repo TWOJ_LOGIN/TWOJE_REPO
python3 scripts/package.py
```

HACS instaluje pliki bezpośrednio z katalogu `custom_components/vwha_phone`
w repozytorium. Wydanie ani osobny załącznik ZIP nie są wymagane. Wydania z tagami
są opcjonalne. To repozytorium niestandardowe, nie pozycja w domyślnym katalogu HACS. Zasady: [HACS](https://www.hacs.xyz/docs/publish/integration/).

## Budowanie i sprawdzanie

Most: JDK 17, Android SDK Platform 36, Build Tools 35.0.0, minimum Android API 26.
Fizycznie sprawdzono Android 12. Nawigacja i komendy są przypięte do VW 4.10.1
z polskim interfejsem; innych wersji i języków nie uznajemy za zweryfikowane.

```sh
JAVA_HOME=/sciezka/do/jdk ANDROID_HOME=/sciezka/do/sdk bash scripts/build.sh
JAVA_HOME=/sciezka/do/jdk ANDROID_HOME=/sciezka/do/sdk bash scripts/build_android.sh
python3 -m pip install -r requirements-test.txt
python3 -m unittest discover -s tests -v
python3 scripts/package.py
```

Testy rzeczywistego telefonu, bez sterowania autem (w natywnej aplikacji /shell
zwraca HTTP 501 i test uwzględnia ten tryb):

```sh
VWHA_TEST_URL=http://192.168.0.185:8129 \
VWHA_TEST_TOKEN_FILE=secrets/api-token.txt \
python3 -m unittest discover -s tests -v
python3 scripts/control.py --host 192.168.0.185 --action charge_limit --percent 80 --dry-run
python3 scripts/probe.py --host 192.168.0.185 --full
```

Testy Java w `tests/ParserChecks.java` uruchamia się przez `app_process` na
Androidzie po kompilacji DEX wraz z klasami mostu. Sprawdzają oddzielenie procentu
baterii, limitu, porady „80%”, czasu i przebiegu oraz odrzucanie złych komend.
Testy klienta Python nie zastępują instalacji integracji na prawdziwym HA.

Pakowanie używa jawnej listy katalogów i sprawdza brak bieżącego tokena w ZIP.
Nie publikuj katalogu `secrets/`, APK Volkswagena, zrzutów UI ani danych telefonu.

## API i bezpieczeństwo

| Endpoint | Funkcja |
|---|---|
| GET / | Panel z polem na token, bez ujawniania danych auta |
| GET /health | Stan mostu; nie potwierdza logowania ani świeżości danych |
| GET /v1/device | Wersja Androida i aplikacji |
| GET /v1/state | Aktualny ekran, bez nawigacji |
| GET /v1/state/full | Pełny odczyt z nawigacją i powrotem |
| POST /v1/commands | Limit, klimatyzacja lub temperatura; wymagane własne id |
| GET /v1/commands/ID | Zapisany stan zadania |
| POST /shell | HTTP 501 w aplikacji Android; dostępny tylko w starszym trybie USB |

`observed_at` oznacza czas odczytu ekranu, nie raportu auta. `vehicle_reported_at`
jest null. Częściowy odczyt ma `partial_read`. Odczyt może zawierać stare dane VW.

W aplikacji Android endpoint `/shell` jest wyłączony (HTTP 501); sterowanie
odbywa się przez typowane komendy. Starszy, opcjonalny tryb DEX/USB nadal ma
pełny endpoint shell i nie ma autostartu. Token w obu trybach traktuj jak hasło. API używa HTTP w zaufanej sieci domowej, nie TLS; nie
przekierowuj portu 8129 do Internetu. Serwer odrzuca klientów spoza adresów
lokalnych/prywatnych. Dla niezaufanej sieci potrzebny jest tunel szyfrujący.
Uprawnienia pliku tokena na SMB zależą również od serwera plików.

Usunięcie aplikacji **vwHA Most** w Androidzie usuwa nowy most i jego prywatne
dane, ale nie aplikację VW. Starszy most USB można zatrzymać przez
`scripts/stop.py` i usunąć jego katalog `/data/local/tmp/vwha`. Usunięcie integracji
z HA nie odinstalowuje aplikacji telefonu.

Klucz podpisu APK jest generowany lokalnie w `secrets/android-debug.keystore`.
Zachowaj go prywatnie, aby kolejne APK mogły aktualizować tę samą aplikację.
Dla stałego podpisu w GitHub Actions ustaw sekrety `VWHA_KEYSTORE_BASE64`
(zawartość tego pliku w Base64) oraz `VWHA_STORE_PASSWORD`. Bez nich workflow
generuje nowy klucz; takie APK nie zaktualizuje instalacji podpisanej innym kluczem.
Obecna aplikacja ma włączony tryb debug dla prywatnego instalatora USB; nie jest
przeznaczona do publikacji w Sklepie Play.

Transport jest zgodny z protokołem [VW Group Connect](https://github.com/its-me-prash/vwgroup-connect-ha/blob/main/custom_components/vag_connect/companion/addon_transport.py).
To osobna integracja. Nie dołączamy kodu ani APK producenta.
Źródła: [climate HA](https://developers.home-assistant.io/docs/core/entity/climate/),
[number HA](https://developers.home-assistant.io/docs/core/entity/number/),
[Android D8](https://developer.android.com/tools/d8).

## Testy autostartu na urządzeniu

Uruchamiaj przy bezczynnych komendach. Tryb process wysyła testowy sygnał
do samej aplikacji; tryb reboot restartuje cały telefon. Skrypt nie uruchamia
mostu po przerwaniu — tylko obserwuje API przez Wi‑Fi. Wymaga debugowego APK
w przypadku testu procesu; odbiornik testowy jest chroniony systemowym
uprawnieniem DUMP, niedostępnym zwykłym aplikacjom.

```sh
python3 scripts/test_restart.py --adb /sciezka/do/adb --serial ID --host IP --mode process
python3 scripts/test_restart.py --adb /sciezka/do/adb --serial ID --host IP --mode reboot
```

## Poprawka zapisu limitu 0.4.3

Po jednym naciśnięciu Zapisz most czeka do 45 s na zakończenie synchronizacji.
Nie naciska Zapisz ponownie. Wymaga dwóch zgodnych odczytów, ponownego otwarcia
ustawień i dwóch zgodnych odczytów na świeżym ekranie. Stara wartość podczas
synchronizacji nie jest od razu traktowana jako niepowodzenie; nieaktywny
przycisk Zapisz nie jest traktowany jako niezapisana zmiana.

Przy braku potwierdzenia wynik zachowuje żądany i odczytany procent, liczbę prób
i stan przycisku. HA pokazuje konkretny powód zamiast ogólnego
command_outcome_check. Niepewnego zapisu nie ponawiamy automatycznie.

Rozpoznane okna z prośbą o ocenę, ostrzeżeniem o zużyciu energii lub dialogiem
systemowym aplikacji są zgłaszane jako wymagające uwagi. Automatyczne
akceptowanie i zamykanie tych okien nie jest jeszcze zaimplementowane.

Regresje odczytu po zapisie: `tests/ChargeVerifierChecks.java`. Sprawdzają
opóźnienie, stale zwracaną starą wartość, niezapisany suwak, synchronizację,
ponowny odczyt innej wartości oraz blokujące okno. Nie wysyłają komend do auta.

### Odzyskiwanie odczytu i zrzuty (0.4.3)

Gdy odczyt blokuje okno lub nierozpoznany widok, most zapisuje diagnostykę, raz ponownie otwiera zadanie aplikacji VW i ponawia odczyt. Nie wymusza zatrzymania procesu ani nie akceptuje komunikatów. Nie zamyka widoku z niezapisanymi zmianami lub aktywnym polem edycji. Ograniczenia liczby żądań w VW powodują oczekiwanie bez ponownego otwierania.

Jeżeli próba nadal zawodzi, kolejne automatyczne próby następują co 30 minut. Termin jest zachowany po restarcie mostu. Po sukcesie wraca interwał ustawiony w HA (domyślnie 30 sekund). Przycisk **Odczytaj teraz** oraz odczyt w panelu telefonu pomijają oczekiwanie. Atrybut `recovery` podaje status i `retry_at`. W czasie oczekiwania API nie zwraca pozornie świeżych wartości.

Panel API → **Diagnostyka odczytu → Pokaż zapisane próby** pozwala pobrać PNG po podaniu tokenu. Pliki są prywatne na telefonie, maksymalnie 20 zapisów (przed/po ponownym otwarciu liczone oddzielnie), bez automatycznego wysyłania. Zrzuty są robione wyłącznie przy widocznym oknie VW/oceny Google Play, bez aktywnego pola edycji/hasła. Android 11+ musi pozwalać na zrzuty przez usługę dostępności; zabezpieczone okna mogą je blokować. Wtedy zapis pozostaje z kodem błędu zamiast obrazu.

API z nagłówkiem `X-Token`: `GET /v1/diagnostics`, `GET /v1/diagnostics/{id}.png`; ręczny odczyt: `GET /v1/state/full/manual`. Ręczny zrzut diagnostyczny: `POST /v1/diagnostics/capture` z `{}`.
