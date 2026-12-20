<img src="src/main/resources/icon.png" width="128">

# Embeddium

> [!NOTE]
> **To jest fork Embeddium przygotowany pod Minecraft 1.19.2 i paczkę Valhelsia 5 (5.3.0).**
> Nie jest wspierany przez autora Embeddium (embeddedt) ani przez CaffeineMC. Błędy z tej wersji zgłaszaj w [Issues tego repozytorium](https://github.com/Retried/embeddium/issues).

## O tym forku

| Typ | Wersja |
|---|---|
| Minecraft | 1.19.2 |
| Forge | 43.3.8 (wersja używana przez Valhelsię 5.3.0) |
| Wersja moda | 0.3.39 |
| Gałąź | `19.2/modernized` (zmiany na bazie Embeddium 0.3.31 dla 1.19.2) |
| Licencja | LGPL-3.0, tak jak oryginał |

Cel: przenieść do 1.19.2 najnowsze poprawki z gałęzi Embeddium dla 1.21 oraz bezpieczne poprawki z Sodium, bez psucia kompatybilności z modami z Valhelsii.

### Instalacja w Valhelsii 5

1. Pobierz jar z [Releases](https://github.com/Retried/embeddium/releases) albo z artefaktów najnowszego zielonego runu w zakładce [Actions](https://github.com/Retried/embeddium/actions) (artefakt `Embeddium` lub `Embeddium-PR`). Użyj pliku bez `-slim` i `-sources`.
2. Wrzuć go do folderu `mods`. Jeśli w paczce jest Rubidium, usuń go, bo Embeddium go zastępuje.
3. Usuń też **Oculus** i **Rubidium Extra** (patrz niżej). Zamiast Rubidium Extra dodaj [SodiumExtras](https://github.com/Retried/SodiumExtras) i [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights) w wersji `1.19.2-forge` (sekcja „Zamiennik Rubidium Extra” niżej).

4. **EntityCulling** zostaw jako osobny mod (wersja 1.19.2 Forge jest w forku [Retried/EntityCulling](https://github.com/Retried/EntityCulling)). Jego kod jest na licencji „tr7zw Protective License” z zakazem użycia komercyjnego, której nie da się połączyć z LGPL-3.0, więc nie jest wbudowany w Embeddium.

### Znane ograniczenia w Valhelsii 5

Valhelsia 5 zawiera Rubidium, Rubidium Extra i Oculus (z paczkami shaderów). Embeddium 0.3 bazuje na Sodium 0.5, a Rubidium 0.6 na Sodium 0.4, więc mody pisane pod wnętrze Rubidium nie działają z Embeddium:
- **Oculus** dla 1.19.2 kończy się na wersji 1.6.9a i odwołuje się do klas Rubidium, których w Embeddium nie ma (np. `gl.compile.ChunkBuildContext`). Embeddium celowo blokuje Oculusa starszego niż 1.6.15, a taki istnieje tylko dla 1.20.1. Na 1.19.2 Embeddium oznacza więc brak shaderów.
- **Rubidium Extra** (ostatnia wersja 0.4.19 dla 1.19.2) też jest pisany pod Rubidium i najpewniej nie zadziała. Zastępują go SodiumExtras i SodiumDynamicLights (zoom jest w SodiumExtras), a zanikanie chunków jest w samym Embeddium (opcja „Chunk Fade-In”).

### Budowanie i testy

- `./gradlew build` buduje jar (wymaga JDK 17).
- `./gradlew runGameTestCiClient` uruchamia automatyczne testy w grze (na serwerze bez monitora przez `xvfb-run`).
- GitHub Actions na każdym pushu i pull requeście budują moda, uruchamiają testy w grze i udostępniają jar jako artefakt. Workflow można też uruchomić ręcznie.

## Zmiany względem oryginalnego Embeddium 0.3.31 (1.19.2)

Kolumna „Źródło” mówi, skąd pochodzi zmiana. „Clean-room” oznacza kod napisany od zera na podstawie samego opisu zmiany: Sodium od wersji 0.6 jest na licencji PolyForm Shield 1.0.0, której nie da się łączyć z LGPL-3.0 (na gałęzi `1.20.1/stable-0.5` dotyczy to wszystkiego od 21.02.2025), więc jego kod z tego okresu nie był czytany ani kopiowany. Kod Sodium sprzed zmiany licencji (LGPL) jest przenoszony normalnie.

### Wydajność i renderowanie

| Zmiana | Opis | Źródło |
|---|---|---|
| Adaptacyjne czekanie CPU na GPU | Render-ahead fencing zastępuje wczesne sprawdzanie sterowników Intel Gen7, które zostało usunięte. | Embeddium 1.21 |
| Mniejsze bufory meshy chunków | Bufory rosną tylko tyle, ile trzeba, co zmniejsza zużycie pamięci. | Embeddium 1.21 |
| Occlusion culling z linią wzroku | Nowa opcja „Use Line-of-Sight Culling” (Wydajność, domyślnie włączona). Dla każdej sekcji odwiedzonej przez przeszukiwanie widoczności liczony jest obszar, do którego może dotrzeć prosty promień z kamery tą samą drogą. Gdy droga skręca tak, że żaden promień nią nie przejdzie (np. daleko wzdłuż tunelu, a potem pionowo w górę szybem), sekcja nie jest przez nią odwiedzana. Metoda jest zachowawcza: sekcje są poszerzone o blok na modele wystające poza sekcję, a obszary z kilku dróg są łączone, więc nic widocznego nie znika. Test na 8 mln losowych promieni nie znalazł żadnego błędnie odrzuconego, a w losowych jaskiniach odwiedzanych jest ok. 15% mniej sekcji (Sodium podaje 8–13% mniej renderowanych sekcji). Kod: `RayWindow`. | Sodium 0.6 `fd6bfc67`, clean-room |
| Sprzętowe kopiowanie obrazu na ekran | Gdy gra kopiuje render target bez mieszania (np. główny obraz na koniec klatki), Embeddium używa `glBlitFramebuffer` zamiast rysowania kwadratu przez shader `blit_screen`. Wyłączenie: `mixin.features.render.compositing=false` w `config/embeddium-mixins.properties` (np. gdy paczka zasobów podmienia shader `blit_screen`). | Sodium 0.6 `27d96446`, clean-room |
| Dokładniejszy kompaktowy format wierzchołków | Ten sam rozmiar 20 bajtów, ale pozycje mają 20 bitów na oś zamiast 16 (1/32768 bloku zamiast 1/2048), a współrzędne tekstur 17 bitów zamiast 15. Usuwa szczeliny i migotanie drobnych elementów modeli oraz przenikanie tekstur przy bardzo dużych atlasach bloków, typowych dla dużych paczek. Bity pochodzą ze współrzędnych mapy światła, które potrzebują tylko 8 bitów. Pozycje są zaokrąglane zamiast obcinane i ograniczane do zakresu zamiast przewijania. | Sodium 0.6 `efb11d8e`, clean-room |
| Sortowanie topologiczne przezroczystości (0.3.40) | Sekcje z przezroczystymi ścianami w różnych kierunkach (woda z bokami, szkło, lód, slime) nie są już sortowane tylko po odległości środków ścian. Przy budowaniu sekcji powstaje graf „rysuj A przed B” dla każdej pary ścian, z których jedna może zasłonić drugą (z cullingiem tylnych ścian: część A jest przed płaszczyzną B, a część B za płaszczyzną A). Gdy graf nie ma cykli, jedna kolejność jest dobra z każdego miejsca i sekcja nie jest już sortowana przy ruchu kamery. W pozostałych przy każdym sortowaniu liczą się tylko ściany widoczne z kamery i pary, które mogą się nakładać na ekranie, a pozostałe cykle są rozbijane od najdalszej ściany. Sekcje z ponad 1024 przezroczystymi ścianami są sortowane jak wcześniej. W testach na losowych scenach wody z bokami złą kolejność miało 0 z 84 tys. par nakładających się ścian (wcześniej 18–19), a na losowych ukośnych ścianach o połowę mniej niż wcześniej. Kod: `QuadOrderGraph`. | Sodium 0.6, clean-room |
| Dzielenie przecinających się przezroczystych ścian (0.3.40) | Dwie przezroczyste ściany, które przecinają się nawzajem, nie mają dobrej kolejności z żadnego miejsca. Przy budowaniu sekcji (do 512 ścian) każda taka ściana jest cięta płaszczyzną drugiej, a pozycje, tekstury, kolor i światło są interpolowane, więc wygląda tak samo. Najwyżej 256 dodatkowych ścian na sekcję. Kod: `QuadSplitter`. | Sodium 0.6, clean-room |
| Asynchroniczny occlusion culling (0.3.36) | Nowa opcja „Async Occlusion Culling” (Wydajność, domyślnie wyłączona, od 0.3.38 działa od razu bez przeładowania renderera). Przeszukiwanie widoczności sekcji (BFS) działa na osobnym wątku zamiast na wątku renderu, co przy dużym dystansie renderowania i w ruchu zdejmuje z niego kilka milisekund na klatkę. Wątek zapisuje tylko listę odwiedzonych sekcji, a listy renderowania i kolejki przebudowy są składane z niej na wątku renderu, więc nic poza samym przeszukiwaniem nie działa równolegle. Wynik jest rysowany klatkę później, dlatego przeszukiwanie używa poszerzonego frustum (tangens połowy kąta widzenia ×1,3), a przy składaniu każda sekcja jest jeszcze raz sprawdzana z aktualnym frustum. Bardzo szybki obrót kamery może przez klatkę pokazać lukę na krawędzi ekranu. Gdy aktywne są „flawless frames” (np. nagrywanie Replay Mod), wątek renderu czeka na wynik. F3 pokazuje czas przeszukiwania z dopiskiem „async” i czas składania. Kod: `AsyncOcclusionCuller`. | pomysł z Nvidium `AsyncOcclusionTracker` (LGPL-3.0), własna implementacja |
| Rzadkie bufory geometrii terenu (0.3.37) | Nowa opcja „Use Sparse Buffers” (Zaawansowane, domyślnie wyłączona, zmiana przeładowuje renderer). Każdy region rezerwuje bufor `GL_ARB_sparse_buffer` o rozmiarze 16× początkowej pojemności, a sterownik daje pamięć tylko stronom (zwykle 64 KiB), na których leżą dane chunków. Bufor rośnie więc bez realokacji i kopiowania całości, obiekt bufora się nie zmienia (nie trzeba przebudowywać VAO), a strony zwolnione po rozładowaniu albo przebudowie chunków są oddawane sterownikowi raz na klatkę, co ogranicza skutki fragmentacji. Dopiero po zapełnieniu rezerwy bufor jest przenoszony do dwa razy większej. Gdy sterownik nie ma rozszerzenia (np. starsze Intele, część sterowników AMD na Windows), opcja jest wyszarzona i działa zwykła arena. Przy włączonej opcji F3 („Geometry Pool”, „Index Pool”) pokazuje faktycznie zajętą pamięć, a nie zarezerwowaną. W teście na Mesa (zink) przy 122 MiB danych arena przeniosła bufor 2 razy zamiast 9, a po zwolnieniu chunków zajmowała 0,13 MiB zamiast 142 MiB. Kod: `SparseBufferPages`, `GlBufferArena`. | pomysł z Nvidium `PersistentSparseAddressableBuffer` (LGPL-3.0), własna implementacja |
| Occlusion culling na GPU (0.3.38) | Nowa opcja „GPU Occlusion Culling” (Wydajność, domyślnie wyłączona, działa od razu bez przeładowania renderera, wymaga OpenGL 4.3). Zaraz po narysowaniu nieprzezroczystego terenu klatki (bryły i cutout) karta graficzna rasteryzuje prostopadłościany wszystkich sekcji z listy renderowania względem bufora głębi, bez zapisu koloru i głębi. Fragment shader z `early_fragment_tests` oznacza w buforze SSBO sekcje, których prostopadłościan ma choć jeden widoczny piksel. Wynik jest odczytywany z fence'em, zwykle 1–2 klatki później (bez czekania na GPU), a sekcje bez widocznego piksela są pomijane przy rysowaniu terenu. To łapie to, czego nie widzi przeszukiwanie grafu: wszystko za ścianami baz, wzgórzami i budynkami. Wynik jest używany ostrożnie: ukryć można tylko sekcję sprawdzoną w najnowszym teście (obrót kamery nigdy nie pokazuje dziur), prostopadłościany są poszerzone o blok i o drogę kamery z 3 klatek, sekcje wokół kamery nie są testowane, a wynik jest odrzucany, gdy kamera odjechała dalej niż poszerzenie. Coś, co wyłania się zza rogu, może więc pojawić się klatkę lub dwie później. Przy „flawless frames” (np. Replay Mod), paczce shaderów i Nvidium opcja się wstrzymuje. F3 pokazuje „GPU Occlusion: ukryte/sprawdzone”. Test na Mesa: za ścianą z otworem ukryte 144 z 206 sekcji, a obraz był identyczny jak bez opcji. Kod: `GpuOcclusionCuller`. | pomysł z Nvidium `TemporalTerrainRasterizer`, `SectionRasterizer` (LGPL-3.0), własna implementacja (odczyt na CPU zamiast mesh shaderów) |
| Occlusion culling na GPU bez odczytu na CPU (0.3.41) | Opcja „GPU Occlusion Culling” działa teraz w całości na karcie graficznej, jeśli ta ma compute shadery i multi-draw-indirect (OpenGL 4.3 albo rozszerzenia `ARB_compute_shader`, `ARB_multi_draw_indirect`, też w kontekście 3.2, jaki dostaje gra). Każda sekcja ma stałe miejsce w buforze widoczności (numer regionu z `GpuSlotAllocator` × 256 + indeks sekcji), do którego test prostopadłościanów wpisuje numer klatki, w której sekcję było widać. Teren jest rysowany przez `glMultiDrawElementsIndirect`: przed każdym przejściem renderer buduje komendy wszystkich regionów naraz, a compute shader zeruje `instanceCount` komend sekcji, których w teście nie było widać. CPU nie czeka na GPU i nie zna wyniku, a wynik jest stary o jedną klatkę zamiast 1–2 (przejścia cutout i przezroczyste w tej samej klatce używają już testu z niej). Zasady ostrożności zostały te same (poszerzone prostopadłościany, sekcje wokół kamery i nowe sekcje zawsze rysowane, wynik odrzucany po dużym ruchu kamery). Starsze karty bez compute shaderów dalej używają odczytu z fence'em. F3 pokazuje „GPU Occlusion: GPU-driven, N sections tested, M draws checked”. Test na Mesa (llvmpipe, też z `MESA_GL_VERSION_OVERRIDE=3.3`): za ścianą z otworem GPU ukryło 131 z 201 komend rysowania, a zrzut ekranu był identyczny co do piksela jak bez opcji. Kod: `GpuCulledDrawCommands`, `GpuOcclusionCuller`. | pomysł z Nvidium (LGPL-3.0), własna implementacja (compute shader i MDI zamiast mesh shaderów) |
| Uproszczony pipeline światła Forge | Dotyczy opcji `experimentalForgeLightPipelineEnabled` w `forge-client.toml`. Embeddium liczy światło wierzchołków bezpośrednio na swoim quadzie, wywołując obliczenia Forge, zamiast budować dla każdego quada `BakedQuad` i przechwytywać wynik sztucznym vertex consumerem. Forge 43 nie ma do tego API, więc metody są wywoływane przez mixin invoker (`QuadLighterAccessor`). | Embeddium 1.0 `c5535166` |
| Pomijanie przezroczystych chmur | Chmury nie są renderowane, gdy tekstura chmur z paczki zasobów jest całkiem przezroczysta. | Sodium `414849bf` (LGPL) |
| Zgodność szybkich cząsteczek z innymi modami | Optymalizacja renderowania cząsteczek wyłącza się sama, gdy inny mod modyfikuje mixinem `SingleQuadParticle`, żeby jego zmiany działały. Wymuszenie: `-Dembeddium.forceFastParticles=true`. | Sodium `0373cc60`, clean-room |

### Poprawki błędów i wykrywanie sprzętu

| Zmiana | Opis | Źródło |
|---|---|---|
| Render pass modeli wielowarstwowych | Bloki z nakładanymi teksturami nie renderują już złej warstwy na wierzchu. | Embeddium 1.21 |
| Mniej konfliktów mixinów | Wyższy priorytet mixinu `ShaderInstance`. | Embeddium 1.21 |
| Odporne wykrywanie karty graficznej | Błąd wykrywania karty graficznej nie wywala już gry przy starcie. | Sodium `7c53462d` (LGPL) |
| Wykrywanie kart na Windows przez D3DKMT | Zamiast OSHI/WMI: szybszy start i dokładne rozpoznanie sterownika OpenGL (ICD) każdej karty. Wersja sterownika NVIDIA jest odczytywana z pliku `nvoglv64.dll`, a nie tylko z napisu wersji OpenGL. Dostosowane do LWJGL 3.3.1 z 1.19.2. Gdy D3DKMT zawiedzie albo nic nie znajdzie, Embeddium wraca do OSHI, a nieznany sterownik jest rozpoznawany po nazwie karty. Linux działa jak wcześniej (PCI w `/sys`). | Sodium `87f165a5`, `7d14b23b` (LGPL) |
| Crash przy budowaniu chunków (0.3.33) | Na 1.19.2 nie ma obsługi Fabric Rendering API, a Embeddium mimo to próbował renderować modele FRAPI, gdy w paczce były klasy Indigo (w Valhelsii np. przy szybach). Takie modele idą teraz zwykłą ścieżką. | własna |
| Przycisk „Video Settings...” (0.3.33) | Po ekranie ustawień Embeddium nie otwiera się już od razu ekran vanilla. | własna |
| Wejście na serwery bez Embeddium (0.3.34) | Kanał sieciowy testów w grze (`embeddium:gametests`) rejestrował się też w normalnej grze, więc serwery bez Embeddium odrzucały połączenie („mismatched mod list”). Kanał nie jest już ładowany poza testami, a brak kanału po drugiej stronie jest akceptowany. | własna |
| Crash ustawień video przez logo moda (0.3.35) | Mody z `logoFile` w podfolderze (np. `assets/<mod>/icon.png`, tak mają Sodium Extras i Sodium Dynamic Lights) wywoływały crash przy otwieraniu zakładek. Teraz taka zakładka dostaje zastępcze logo. | własna |
| Entity culling przy modzie EntityCulling (0.3.35) | Gdy zainstalowany jest osobny mod EntityCulling, własny entity culling Embeddium jest zawsze wyłączony (opcja wyszarzona), żeby oba mody nie ukrywały tych samych obiektów. | własna |
| Bloki Create z Flywheel (0.3.35) | Flywheel 0.6 dowiaduje się o blokach rysowanych instancjonowaniem (np. zakręty torów, wały, koła zębate Create) tylko z przebudowy chunka, przez mixin do klasy Rubidium, której Embeddium już nie ma. Takie bloki były niewidoczne. Embeddium przekazuje je teraz Flywheelowi sam (API 0.6.9+ i 0.6.8). | własna |
| Bloki ze śniegiem z Snow! Real Magic (0.3.35) | Snow! Real Magic rysuje zaśnieżone bloki (np. półpłytki, schody, płoty pod śniegiem) przez mixin do klasy Rubidium, której Embeddium już nie ma. Takie bloki nie rysowały się wcale, a mimo to zasłaniały sąsiednie ściany, więc przez nie było widać jaskinie („x-ray”). Embeddium wywołuje teraz renderowanie Snow! Real Magic sam. | własna |
| Połączone tekstury z Connectedness (0.3.35) | Connectedness (port Continuity) rysuje połączone tekstury, np. szkła, przez Fabric Rendering API z moda Reforgium. Reforgium podpina się pod klasy Rubidium, których Embeddium już nie ma, więc szkło rysowało się bez połączeń. Embeddium uruchamia teraz takie modele samo, przez publiczne API FRAPI, i rysuje ich czworokąty zwykłą ścieżką. | własna |
| Biomy dla Connectedness (0.3.35) | Connectedness odczytuje biom bloku podczas budowania chunka przez metodę `WorldSlice.getBiomeAccess()` z Rubidium, szukaną refleksją. W Embeddium jej nie było, więc połączone tekstury ograniczone do biomów (`biomes=` w paczkach zasobów) nie dostawały żadnego biomu. Embeddium ma teraz tę metodę i zwraca biom z kopii danych chunka. | własna |
| Woda przy dużym spadkoroślu (0.3.39) | Obejście MC-227038: duży spadkorośl był rejestrowany jako blok zasłaniający, choć liść zakrywa tylko część bloku, więc ściany sąsiadów (najbardziej widać to przy wodzie wokół zalanego spadkorośla) były pomijane i w wodzie robiły się dziury. Spadkorośl nie zasłania już sąsiednich ścian (nie zmienia to światła). Wyłączenie: `mixin.workarounds.big_dripleaf_occlusion=false` w `config/embeddium-mixins.properties`. | pomysł z Sodium `5088562` (PolyForm), kod własny |
| Czytelny błąd przy złej wersji | `mods.toml` wymaga `minecraft [1.19.2]` i `forge [43.3.8,)`, więc zła wersja daje komunikat zamiast crasha. | własna |

### Opcje i interfejs

| Zmiana | Opis | Źródło |
|---|---|---|
| „Use Smooth Entity Lighting” | Nowa opcja (Jakość, domyślnie wyłączona). Oświetlenie bytów i obrazów zmienia się płynnie przy przechodzeniu między blokami. | Embeddium 1.16.5 |
| „Chunk Fade-In” | Nowa opcja (Jakość, domyślnie wyłączona), odpowiednik „Chunk Fade In Quality” z Rubidium Extra (Valhelsia miała tam FANCY). Nowo wczytane chunki wyłaniają się z koloru mgły zamiast pojawiać się nagle: Fast to krótkie liniowe przejście (0,3 s), Fancy dłuższe i wygładzone (0,75 s). Działa tylko przy pierwszym zbudowaniu sekcji, więc stawianie bloków niczego nie miga. Gdy opcja jest wyłączona, shader terenu jest taki sam jak wcześniej. | własna, wzorowana na Rubidium Extra |
| „Use Spherical Fog” (0.3.39) | Nowa opcja (Jakość, domyślnie wyłączona). Mgła na granicy zasięgu renderowania jest liczona po prawdziwej odległości od kamery (kuliście) zamiast walcowo, więc przy patrzeniu w górę i w dół (np. z góry, w wąwozie) nie widać płaskiej „ściany” mgły. Teren daleko nad i pod graczem zanika trochę wcześniej. Mgła pod wodą i w lawie się nie zmienia. Kod: `ChunkShaderFogComponent`. | pomysł z Sodium `84488d8` (PolyForm), kod własny (przez uniform `u_FogShape`, bez osobnego wariantu shadera) |
| „Chunk Updates” (0.3.40) | Przełącznik „Always Defer Chunk Updates” zastąpiły trzy tryby (Wydajność): **Always Defer** (jak wcześniej włączony przełącznik, domyślny), **Defer One Frame** (zmiany bloków i sortowanie w pobliżu gracza są zlecane od razu, a następna klatka czeka na to, czego jeszcze nie skończono, więc pojawiają się najwyżej klatkę później, bez zatrzymywania klatki, która je zleciła) i **Never Defer** (jak wcześniej wyłączony przełącznik). Stare ustawienie jest przejmowane i dalej zapisywane, więc starsze wersje Embeddium czytają to samo. | Sodium 0.6 „Chunk Updates”, clean-room |
| Tryb edycji suwaków | Enter na zaznaczonym suwaku włącza tryb edycji (suwak dostaje obwódkę), w którym wartość zmieniają też strzałki góra/dół. Shift + kółko myszy nad suwakiem zmienia wartość o jeden krok, samo kółko dalej przewija stronę. Strzałki lewo/prawo działają jak wcześniej. | TexTrue's Embeddium Options (MIT, `licenses/rso.txt`) |
| Więcej statystyk w F3 | Liczba widocznych sekcji (w tym z geometrią) i regionów oraz czas przejścia BFS widoczności (ostatni i średni), obok istniejącej linii z pamięcią GPU na geometrię terenu. Ułatwia szukanie przyczyn spadków FPS w dużych paczkach. | pomysł z Nvidium |
| Ukryta zakładka „Shader Packs...” | Moduł paczek shaderów jest wyłączony: zakładka otwierająca Oculusa/Iris nie pojawia się w ustawieniach wideo (`ENABLE_SHADER_PACK_BUTTON` w `EmbeddiumVideoOptionsScreen`). Propozycje związane z shaderami są w sekcji „Odłożone i celowo pominięte”. | własna |

### Build, testy i wydania

| Zmiana | Opis | Źródło |
|---|---|---|
| Forge 43.3.8, wersja 0.3.33 | Build pod wersję Forge używaną przez Valhelsię 5.3.0. | własna |
| Build bez BrandonsCore | Mixin kompatybilności z BrandonsCore wskazuje klasę po nazwie (`@Pseudo`), więc build nie potrzebuje już jara BrandonsCore dla 1.20.1 ani mavena covers1624. | własna |
| CI dla pull requestów | Testy w grze i jar jako artefakt także dla pull requestów. | własna |
| Test zgodności `compat-test` | Testy w grze z modami z Valhelsii 5 (Create 0.5.1.a + Flywheel 0.6.8.a, Immersive Engineering, Supplementaries + Moonlight, Quark + AutoRegLib) w wersjach 1.19.2 Forge z Modrinth, przypiętych po ID wersji. Nowsze Create wymaga Flywheela 0.6.9+, który jest tylko wewnątrz jara Create i nie działa w środowisku dev. Uruchamiane są tylko testy Embeddium (testy logiki innych modów, np. Create, są pomijane), a przy błędzie ładowania test kończy się od razu i pokazuje przyczynę w adnotacji. Lokalnie: `./gradlew runGameTestCiClient -Pembeddium.compat_test`. | własna |
| `compat-test` z modami dodatkowymi | Buduje też SodiumExtras i SodiumDynamicLights (gałąź `main`, przy ręcznym uruchomieniu można podać inne) dla 1.19.2 na jarze tego Embeddium (`.github/scripts/build-extra-mod.sh`) i uruchamia testy w grze razem z nimi i z modami Valhelsii. | własna |
| Stabilne testy w grze (0.3.39) | Testy startowały zaraz po wejściu do świata, gdy serwer jeszcze oświetlał i wysyłał chunki, a potem każdy test blokował wątek serwera, czekając na klienta. Chunki obok dalszych obszarów testowych potrafiły więc nie dotrzeć przed upływem 30 s i ostatni test losowo kończył się błędem „not built” (`testGpuOcclusionCulling` w `build-snapshot`, `build-release` i `compat-test`). Teraz testy zaczynają się dopiero, gdy klient ma gotowe wszystkie chunki pod obszarami testów (najwyżej 60 s), a czekanie w teście przez `managedBlock` pozwala serwerowi dalej obsługiwać pakiety. Przy przekroczeniu czasu log pokazuje stan każdej niezbudowanej sekcji i jej sąsiadów. | własna |
| Wydania z tagów | Wypchnięcie taga (np. `0.3.33-mc1.19.2`) buduje jar release bez sufiksu beta, uruchamia testy w grze i tworzy GitHub Release z jarem. Workflow można też uruchomić ręcznie dla istniejącego taga. Stary krok `publishMods` (publikacja na CurseForge/Modrinth oryginału) został usunięty. | własna |

### Zamiennik Rubidium Extra

Funkcje Rubidium Extra są w dwóch osobnych modach (MIT), bo Embeddium ma zostać czystym modem wydajnościowym. Oba mają cel `1.19.2-forge` (Forge 43.3.8) i strony w ustawieniach wideo przez wbudowane API Embeddium (`OptionGUIConstructionEvent`), bez Sodium Options API:
- [SodiumExtras](https://github.com/Retried/SodiumExtras): licznik FPS, pełny ekran bez ramki, wyłączanie mgły i cienia czcionki, wysokość chmur, culling bytów i block entities po odległości, True Darkness, zoom (klawisz C: przytrzymanie, przełączanie lub stały, kółko myszy zmienia przybliżenie, płynne przejście, niższa czułość myszy, opcjonalna kamera kinowa). Zanikanie chunków jest w samym Embeddium (opcja „Chunk Fade-In”), bo wymaga zmiany shadera terenu. Przy pierwszym starcie, gdy nie ma jeszcze `sodiumextras-client.toml`, przejmuje ustawienia z `config/rubidium_extras.toml`, więc Valhelsia wygląda tak samo jak z Rubidium Extra.
- [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights): dynamiczne światło od przedmiotów w ręce, płonących bytów, TNT itd.

Budowanie: najprościej z katalogu tego repo przez `.github/scripts/build-extra-mod.sh <katalog moda> <nazwa>` (tak jak robi to CI). Skrypt buduje jar tego Embeddium i wkłada go do `../sodium-options-api/dist` obok moda, bo publiczne Embeddium 0.3.18.1 dla 1.19.2 nie ma API opcji. Potem w kopii moda zostawia tylko cel 1.19.2 (pozostałe cele wymagają lokalnie budowanego Sodium Options API) i kopiuje gotowy jar do `extra-mods-1.19.2/`. Skrypt zmienia `settings.gradle.kts` w tej kopii, więc użyj osobnego klona.

### Nvidium (osobny mod, tylko karty NVIDIA)

[Retried/nvidium](https://github.com/Retried/nvidium/tree/19.2/forge) ma na gałęzi `19.2/forge` port Nvidium (LGPL-3.0) z gałęzi `sodium_0.5` na Forge 1.19.2 jako dodatek do tego Embeddium. Na kartach NVIDIA GTX 16xx / RTX (Turing i nowsze) rysuje teren przez mesh shadery, z cullingiem na GPU i dużym zasięgiem. Na innych kartach i przy paczce shaderów wyłącza się sam, a teren rysuje zwykły renderer Embeddium. Własne asynchroniczne BFS Nvidium zostało pominięte, bo to samo robi opcja Embeddium „Async Occlusion Culling”. Embeddium nie ostrzega już o „tainted” instancji z powodu mixinów Nvidium (`nvidium` jest na liście dozwolonych modów w `MixinTaintDetector`), bo jego haki (`ShaderModBridge.isNvidiumEnabled`) są przewidziane właśnie dla niego.

## Propozycje dalszych zmian

Przegląd z 20.12.2026: repozytoria projektu (Embeddium 1.21/1.0, Sodium, Nvidium, SodiumExtras, SodiumDynamicLights, EntityCulling) oraz podobne mody. Pomysły, które pokrywają mody już używane w paczce (ImmediatelyFast, Dynamic FPS, Cull Leaves, BadOptimizations), są w sekcji „Celowo pominięte”. Wszystkie poprawki z gałęzi Embeddium `20.1/forge` i `21.1/neoforge`, które dotyczą 1.19.2, już tu są, więc propozycje pochodzą z nowszego Sodium (tylko clean-room, patrz wyżej) i z innych modów. Kod z modów na licencji zgodnej z LGPL-3.0 (LGPL, MIT, ISC) można przenieść z zachowaniem licencji, z pozostałych bierzemy tylko pomysł.

Trudność: **Łatwa** to kilka-kilkanaście linii w jednym miejscu, **Średnia** to nowa opcja albo mixin w kilku klasach i test w grze, **Trudna** to zmiana ścieżki renderowania terenu albo duży nowy podsystem.

### Embeddium

Brak otwartych propozycji: wszystkie zostały zrobione albo celowo pominięte.

### SodiumExtras (zamiennik Rubidium Extra)

Rubidium Extra w Valhelsii miał też szybkie skrzynie, szybkie łóżka i ukrywanie JEI. SodiumExtras ma już dla nich napisy w plikach językowych, ale nie ma implementacji, a import `rubidium_extras.toml` je pomija.

| Trudność | Propozycja | Źródło | Uwagi |
|---|---|---|---|
| Łatwa | „Hide JEI Until Searching”: lista przedmiotów JEI ukryta, dopóki pole wyszukiwania jest puste. | Rubidium Extra | Wymaga JEI 11 (1.19.2) jako opcjonalnej zależności. Przejąć ustawienie z `rubidium_extras.toml`. |
| Średnia | „Use Fast Chests”: skrzynie (także pułapkowe i Ender) rysowane jako zwykła geometria chunka zamiast block entity, kosztem animacji wieka. | Rubidium Extra, FastChest (MIT) | Wymaga modelu bloku dla skrzyni i hooka w budowaniu chunków Embeddium. Przejąć ustawienie z `rubidium_extras.toml`. |
| Średnia | „Use Fast Beds”: łóżka rysowane jako geometria chunka. | Rubidium Extra | Ten sam mechanizm co szybkie skrzynie. |
| Średnia | Przełączniki z Sodium Extra: animacje tekstur (woda, lawa, ogień, portal), rodzaje cząsteczek, elementy nieba (gwiazdy, słońce, księżyc), pogoda, promienie beaconów. | pomysł z Sodium Extra (LGPL-3.0) | SodiumExtras jest na MIT, więc własna implementacja zamiast kopiowania kodu. |

SodiumDynamicLights, EntityCulling i Nvidium nie mają nowych propozycji: SodiumDynamicLights ma już źródła światła z plików JSON w formacie LambDynamicLights, EntityCulling dla 1.19.2 ma tick culling, a z Nvidium zostało tylko rysowanie przez `glMultiDrawElementsIndirect` (tabela wyżej).

## Odłożone i celowo pominięte

### Shadery (odłożone na później)

Na razie nie robimy nic, co dotyczy paczek shaderów. Wrócimy do tego później.

| Trudność | Propozycja | Uwagi |
|---|---|---|
| Trudna | Port Oculusa 1.19.2 na wewnętrzne API Embeddium (Sodium 0.5), wzorowany na wsparciu Embeddium w Oculusie 1.6.15+ dla 1.20.1. | Oculus jest na LGPL-3.0. Bez tego Valhelsia z Embeddium nie ma shaderów. |
| Łatwa | Włączyć z powrotem zakładkę „Shader Packs...” (`ENABLE_SHADER_PACK_BUTTON = true`), gdy będzie zgodny Oculus. | Zależy od punktu wyżej. |
| Średnia | Dopasować zakres wersji Oculusa w `mods.toml` (dziś `(1.6.15,)`) do sportowanego Oculusa. | Zależy od portu. |
| Średnia | Dodać Oculusa i paczkę shaderów z Valhelsii (Complementary) do testu `compat-test`. | Zależy od portu. |
| Łatwa | Sprawdzić optymalizację render passów z aktywnymi shaderami (dziś jest wtedy wyłączona przez `ShaderModBridge`). | Zależy od portu. |

### Celowo pominięte

Sprawdzone i świadomie niewprowadzone, bo w 1.19.2 są niepotrzebne, niemożliwe albo szkodliwe.

| Propozycja | Źródło | Powód |
|---|---|---|
| Opcja „Block Transparency Limits” | Sodium 0.6 (wg wcześniejszej propozycji) | Nie znaleźliśmy opisu takiej opcji w Sodium 0.6, a kodu Sodium nie czytamy. Limity sortowania i dzielenia ścian (1024 ściany na graf, 512 na dzielenie, 256 nowych ścian) są stałymi w kodzie, bez osobnej opcji. Sortowanie wyłącza dalej „Use Translucent Face Sorting”. |
| Sprawdzanie bytów z frustum przed widocznymi sekcjami | Sodium `aa9d23a` (PolyForm) | Na 1.19.2 już tak jest: `EntityRendererMixin` wywołuje sprawdzanie sekcji dopiero po teście frustum z vanilla, więc byty za kamerą (także bardzo duże) są odrzucane tanim testem. Zmieniony tylko nieaktualny komentarz `TODO` w `SodiumWorldRenderer.isEntityVisible`. |
| Nowe API opcji z Embeddium 1.0 | Embeddium 1.0 | To głównie przeniesienie tych samych klas opcji z `me.jellysquid.mods.sodium.client.gui.options` do `org.embeddedt.embeddium.api.options`. Na 1.19.2 zepsułoby to wszystkie dodatki zbudowane pod obecne API (w tym SodiumExtras i SodiumDynamicLights), a nie daje nowych możliwości: zdarzenia `OptionGUIConstructionEvent`, `OptionPageConstructionEvent` i `OptionGroupConstructionEvent` już tu są. |
| Pozycje w vertex buffer writerze | Embeddium 1.21 | Poprawiany kod (API `BufferBuilder` z 1.21) nie istnieje w 1.19.2. |
| Flush chunk vertex consumerów | Embeddium 1.21 | Poprawiany kod nie istnieje w 1.19.2. |
| Culling bytów na smyczy | Embeddium 1.21 | Poprawiany kod nie istnieje w 1.19.2. |
| Wbudowanie EntityCulling | [Retried/EntityCulling](https://github.com/Retried/EntityCulling) | Licencji „tr7zw Protective License” z zakazem użycia komercyjnego nie da się połączyć z LGPL-3.0. Zostaje osobnym modem (patrz instalacja). |
| Nieprzechowywanie światła otoczenia w cache światła ścian | Sodium `e23db9e2` (PolyForm) | Błąd z Sodium (liście „bushy leaves” bez cieniowania kierunkowego, issue #2806) najpewniej wynikał z zapisywania w cache danych ściany, które zależą od konkretnego quada (kodu poprawki nie czytaliśmy). W Embeddium 1.19.2 cache (`AoFaceData`) trzyma tylko AO i mapę światła, a cieniowanie strony jest mnożone osobno dla każdego quada (`applySidedBrightness`), więc tego błędu tu nie ma. |
| Tekstury chmur o dowolnych wymiarach | Sodium `05010af9` | Renderer chmur Embeddium już zawija współrzędne przez `floorMod` dla dowolnej szerokości i wysokości. |
| Wyładowywanie chunków bez opóźnienia | Sodium `496b3c85` | Embeddium 1.19.2 usuwa chunk z renderera od razu po pakiecie „forget chunk” i po `ClientLevel.unload`, więc nie ma tu opóźnienia. |
| Kolejność bitmaski cullingu bytów | Sodium `8cd9dc9e` | Renderer modeli bytów w Embeddium 1.19.2 nie ma cullingu ścian przez bitmaskę. |
| Rozpoznawanie Prism Launchera | Sodium `704c31e8` | Poprawia komunikat sprawdzania wersji LWJGL, którego Embeddium 1.19.2 nie ma. |
| Rozpoznawanie Intel Xe | Sodium `4390faed` | Dotyczy rozpoznawania kart po nazwie sterownika (`ig12icd` itd.). Embeddium rozpoznaje dostawcę po nazwie i identyfikatorze PCI (`0x8086`), więc karty Intel Xe już są wykrywane. |
| Pozostałe poprawki LGPL z Sodium 0.5.x | Sodium 0.5.x (LGPL) | Embeddium 1.19.2 ma je we własnej wersji: przestawianie quadów wody, granice tablic kolorów biomów, eliminacja ukrytych ścian, frustum culling poza wysokością świata, obsługa efektów wymiaru dla chmur. |
| Chmury w trybie Fabulous | Sodium (LGPL) | Dotyczy tylko 1.20.5+. |
| Strumieniowe wysyłanie danych przez trwale zmapowany bufor | Nvidium `UploadingBufferStream` | Embeddium już to ma (`MappedStagingBuffer`). |
| Kompaktowy format wierzchołków | Nvidium `NvidiumCompactChunkVertex` | Embeddium ma własny, dokładniejszy (patrz zmiany wyżej). |
| Batching HUD i GUI, atlas map w ramkach | ImmediatelyFast (LGPL-3.0) | Pokryte przez ImmediatelyFast (backport dla 1.19.2) zainstalowany w paczce. |
| Pomijanie przeliczania lightmapy | BadOptimizations (ISC) | Pokryte przez BadOptimizations dla 1.19.2 zainstalowany w paczce. |
| Culling ścian między blokami liści | Cull Leaves, MoreCulling | Pokryte przez Cull Leaves dla 1.19.2 zainstalowany w paczce. |
| Niższy limit FPS w tle (w SodiumExtras) | Dynamic FPS (MIT) | Pokryte przez Dynamic FPS dla 1.19.2 zainstalowany w paczce. |

---

## Oryginalny opis Embeddium

[![Modrinth Downloads](https://img.shields.io/modrinth/dt/sk9rgfiA?label=Modrinth&labelColor=%232D2D2D)](https://modrinth.com/mod/embeddium)
[![Modrinth Version](https://img.shields.io/modrinth/v/sk9rgfiA?label=Latest%20version&labelColor=%232D2D2D)](https://modrinth.com/mod/embeddium/versions)
[![](http://cf.way2muchnoise.eu/short_embeddium_downloads.svg)](https://www.curseforge.com/minecraft/mc-mods/embeddium)
[![](http://cf.way2muchnoise.eu/versions/Available%20for_embeddium_full.svg)](https://www.curseforge.com/minecraft/mc-mods/embeddium/files)

Embeddium is a free and open-source performance mod for Minecraft clients. It is based on the last FOSS-licensed version of the Sodium codebase, and includes additional bugfixes & features for better mod compatibility.

Despite being forked from Sodium, Embeddium is **not supported by CaffeineMC**. Do not report issues encountered with it to their bug tracker or in their Discord. I have my own [Discord server](https://discord.gg/rN9Y7caguP) for my mods.

## Highlights

* All performance improvements from Sodium 0.5.8 and earlier, i.e. a rewritten terrain renderer, various optimizations to the immediate-mode rendering pipeline (used by entities, GUIs, block entities, etc.), and other miscellaneous improvements
* Available for Minecraft Forge on 1.20.1 and older, and Fabric/NeoForge on 1.20.1 and newer
* Integrated Fabric Rendering API support (Indium is no longer required, and will not work with Embeddium)
* Frequent patch updates to fix mod compatibility issues soon after being reported & reproduced
* Additional APIs for mod integration
* Optional support for translucency sorting (can be enabled in Video Settings)

## For developers

If you're looking to add Embeddium to your development environment, please take a look at the [dedicated wiki page](https://github.com/embeddedt/embeddium/wiki/For-Developers) for instructions & recommended guidelines for integration.

## Credits

* JellySquid & the CaffeineMC team, for making Sodium in the first place, without which this project would not be possible
* Asek3, for the initial port to Forge
* XFactHD, for providing a list of gamebreaking Rubidium issues to start this work off, and for testing early builds
* Pepper, for their invaluable assistance with getting Forge lighting to work on Sodium 0.5
* @CelestialAbyss and @input-Here for making the new logo design

## License

Embeddium is licensed under the Lesser GNU General Public License version 3.

Portions of the option screen code are based on Reese's Sodium Options by FlashyReese, and are used under the terms of
the [MIT license](https://opensource.org/license/mit), located in `src/main/resources/licenses/rso.txt`. 
