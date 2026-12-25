<img src="src/main/resources/icon.png" width="128">

# Embeddium dla Minecraft 1.19.2

[English](README.md) | **Polski**

> [!NOTE]
> **To jest fork Embeddium przygotowany pod Minecraft 1.19.2 i paczkę Valhelsia 5 (5.3.0).**
> Nie jest wspierany przez autora Embeddium (embeddedt) ani przez CaffeineMC. Błędy z tej wersji zgłaszaj w [Issues tego repozytorium](https://github.com/Retried/embeddium/issues).

## Spis treści

- [W skrócie](#w-skrócie)
- [Instalacja w Valhelsii 5](#instalacja-w-valhelsii-5)
- [Znane ograniczenia](#znane-ograniczenia)
- [Mody towarzyszące](#mody-towarzyszące)
- [Co się zmieniło](#co-się-zmieniło)
  - [Wydajność i renderowanie](#wydajność-i-renderowanie)
  - [Poprawki błędów i zgodność z modami](#poprawki-błędów-i-zgodność-z-modami)
  - [Opcje i interfejs](#opcje-i-interfejs)
  - [Build, testy i wydania](#build-testy-i-wydania)
- [Propozycje](#propozycje)
- [Odłożone i celowo pominięte](#odłożone-i-celowo-pominięte)
- [Budowanie i testy](#budowanie-i-testy)
- [Oryginalny opis Embeddium](#oryginalny-opis-embeddium)

## W skrócie

| | |
|---|---|
| Minecraft | 1.19.2 |
| Forge | 43.3.8 lub nowszy (wersja używana przez Valhelsię 5.3.0) |
| Wersja moda | 0.3.44 |
| Gałąź | `19.2/modernized` (na bazie Embeddium 0.3.31 dla 1.19.2) |
| Licencja | LGPL-3.0, tak jak oryginał |

Cel: przenieść do 1.19.2 najnowsze poprawki z gałęzi Embeddium dla 1.21 oraz bezpieczne poprawki z Sodium, bez psucia kompatybilności z modami z Valhelsii.

## Instalacja w Valhelsii 5

1. Pobierz jar z [Releases](https://github.com/Retried/embeddium/releases) albo z artefaktów najnowszego zielonego runu w zakładce [Actions](https://github.com/Retried/embeddium/actions) (artefakt `Embeddium` lub `Embeddium-PR`). Użyj pliku bez `-slim` i `-sources`.
2. Wrzuć go do folderu `mods` i usuń **Rubidium**, bo Embeddium go zastępuje.
3. Usuń też **Oculus** i **Rubidium Extra** (patrz [Znane ograniczenia](#znane-ograniczenia)).
4. Zamiast Rubidium Extra dodaj [SodiumExtras](https://github.com/Retried/SodiumExtras) i [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights) w wersji `1.19.2-forge`.
5. **EntityCulling** zostaw jako osobny mod (wersja 1.19.2 Forge jest w forku [Retried/EntityCulling](https://github.com/Retried/EntityCulling)).

## Znane ograniczenia

Valhelsia 5 zawiera Rubidium, Rubidium Extra i Oculus (z paczkami shaderów). Embeddium 0.3 bazuje na Sodium 0.5, a Rubidium 0.6 na Sodium 0.4, więc mody pisane pod wnętrze Rubidium nie działają z Embeddium:

- **Brak shaderów.** Oculus dla 1.19.2 kończy się na wersji 1.6.9a i odwołuje się do klas Rubidium, których w Embeddium nie ma (np. `gl.compile.ChunkBuildContext`). Embeddium celowo blokuje Oculusa starszego niż 1.6.15, a taki istnieje tylko dla 1.20.1. Prace nad shaderami są odłożone (patrz [Odłożone i celowo pominięte](#odłożone-i-celowo-pominięte)).
- **Rubidium Extra** (ostatnia wersja 0.4.19 dla 1.19.2) też jest pisany pod Rubidium i najpewniej nie zadziała. Zastępują go SodiumExtras i SodiumDynamicLights, a zanikanie chunków jest w samym Embeddium (opcja „Chunk Fade-In”).

## Mody towarzyszące

### Zamiennik Rubidium Extra

Funkcje Rubidium Extra są w dwóch osobnych modach (MIT), bo Embeddium ma zostać czystym modem wydajnościowym. Oba mają cel `1.19.2-forge` (Forge 43.3.8) i strony w ustawieniach wideo przez wbudowane API Embeddium (`OptionGUIConstructionEvent`), bez Sodium Options API.

- [SodiumExtras](https://github.com/Retried/SodiumExtras): licznik FPS, pełny ekran bez ramki, wyłączanie mgły i cienia czcionki, wysokość chmur, culling bytów i block entities po odległości, True Darkness oraz zoom (klawisz C: przytrzymanie, przełączanie lub stały; kółko myszy zmienia przybliżenie, płynne przejście, niższa czułość myszy, opcjonalna kamera kinowa).
  - Od 2.1.0 także strona „Details” z przełącznikami jak w Sodium Extra: animacje tekstur (wszystkie, woda, lawa, ogień, portal, inne bloki), cząsteczki (wszystkie, krople deszczu, niszczenie i kopanie bloków), niebo, gwiazdy, słońce, księżyc, padający deszcz i śnieg, promienie beaconów.
  - „Hide JEI and EMI Until Searching”: listy przedmiotów JEI i EMI są puste, dopóki w ich wyszukiwarce nic nie wpiszesz (spacja pokazuje wszystko). Ustawienie jest przejmowane z „Hide JEI Until Searching” w `rubidium_extras.toml`.
  - Przy pierwszym starcie, gdy nie ma jeszcze `sodiumextras-client.toml`, przejmuje ustawienia z `config/rubidium_extras.toml`, więc Valhelsia wygląda tak samo jak z Rubidium Extra.
  - Szybkich skrzyń i łóżek nie ma, bo robi to Enhanced Block Entities z paczki (patrz [Celowo pominięte](#odłożone-i-celowo-pominięte)). Zanikanie chunków jest w samym Embeddium, bo wymaga zmiany shadera terenu.
- [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights): dynamiczne światło od przedmiotów w ręce, płonących bytów, TNT itd.

Budowanie: z katalogu tego repo przez `.github/scripts/build-extra-mod.sh <katalog moda> <nazwa>` (tak jak robi to CI). Skrypt buduje jar tego Embeddium i wkłada go do `../sodium-options-api/dist` obok moda, bo publiczne Embeddium 0.3.18.1 dla 1.19.2 nie ma API opcji. Potem w kopii moda zostawia tylko cel 1.19.2 (pozostałe cele wymagają lokalnie budowanego Sodium Options API) i kopiuje gotowy jar do `extra-mods-1.19.2/`. Skrypt zmienia `settings.gradle.kts` w tej kopii, więc użyj osobnego klona.

### Nvidium (tylko karty NVIDIA)

[Retried/nvidium](https://github.com/Retried/nvidium/tree/19.2/forge), gałąź `19.2/forge`, to port Nvidium (LGPL-3.0) z gałęzi `sodium_0.5` na Forge 1.19.2 jako dodatek do tego Embeddium.

- Na kartach NVIDIA GTX 16xx / RTX (Turing i nowsze) rysuje teren przez mesh shadery, z cullingiem na GPU i dużym zasięgiem.
- Na innych kartach i przy paczce shaderów wyłącza się sam, a teren rysuje zwykły renderer Embeddium.
- Własne asynchroniczne BFS Nvidium zostało pominięte, bo to samo robi opcja Embeddium „Async Occlusion Culling”.
- Embeddium nie ostrzega o „tainted” instancji z powodu mixinów Nvidium: `nvidium` jest na liście dozwolonych modów w `MixinTaintDetector`, bo jego haki (`ShaderModBridge.isNvidiumEnabled`) są przewidziane właśnie dla niego.

### EntityCulling

Zostaje osobnym modem ([Retried/EntityCulling](https://github.com/Retried/EntityCulling) ma wersję 1.19.2 Forge). Jego kod jest na licencji „tr7zw Protective License” z zakazem użycia komercyjnego, której nie da się połączyć z LGPL-3.0, więc nie jest wbudowany w Embeddium. Gdy jest zainstalowany, własny entity culling Embeddium jest wyłączony.

## Co się zmieniło

W porównaniu z oryginalnym Embeddium 0.3.31 dla 1.19.2. Wersja w nawiasie, np. (0.3.40), mówi, w którym wydaniu pojawiła się zmiana.

Kolumna **Źródło** mówi, skąd pochodzi zmiana:

- **Embeddium 1.21 / 1.0 / 1.16.5**: przeniesione z innej gałęzi Embeddium.
- **Sodium (LGPL)**: kod Sodium sprzed zmiany licencji, przeniesiony normalnie.
- **clean-room**: kod napisany od zera na podstawie samego opisu zmiany. Sodium od wersji 0.6 jest na licencji PolyForm Shield 1.0.0, której nie da się łączyć z LGPL-3.0 (na gałęzi `1.20.1/stable-0.5` dotyczy to wszystkiego od 21.02.2025), więc jego kod z tego okresu nie był czytany ani kopiowany.
- **własna**: napisane dla tego forka.

### Wydajność i renderowanie

| Zmiana | Co daje | Źródło |
|---|---|---|
| Adaptacyjne czekanie CPU na GPU | Render-ahead fencing zastępuje wczesne sprawdzanie sterowników Intel Gen7, które zostało usunięte. | Embeddium 1.21 |
| Mniejsze bufory meshy chunków | Bufory rosną tylko tyle, ile trzeba, co zmniejsza zużycie pamięci. | Embeddium 1.21 |
| Occlusion culling z linią wzroku | „Use Line-of-Sight Culling” (Wydajność, domyślnie włączona). Pomija sekcje, do których nie dociera żaden prosty promień z kamery, np. daleko wzdłuż tunelu, a potem w górę szybem. W jaskiniach ok. 15% mniej odwiedzanych sekcji. | Sodium 0.6 `fd6bfc67`, clean-room |
| Sprzętowe kopiowanie obrazu na ekran | Końcowy obraz jest kopiowany przez `glBlitFramebuffer` zamiast rysowania shaderem. | Sodium 0.6 `27d96446`, clean-room |
| Dokładniejszy kompaktowy format wierzchołków | Te same 20 bajtów na wierzchołek, ale dokładniejsze pozycje i współrzędne tekstur. Usuwa szczeliny i migotanie drobnych elementów modeli oraz przenikanie tekstur przy bardzo dużych atlasach bloków w dużych paczkach. | Sodium 0.6 `efb11d8e`, clean-room |
| Sortowanie topologiczne przezroczystości (0.3.40) | Woda, szkło, lód i slime ze ścianami w różnych kierunkach są rysowane w dobrej kolejności, a sekcje, które mają jedną dobrą kolejność z każdego miejsca, nie są już sortowane przy ruchu kamery. | Sodium 0.6, clean-room |
| Dzielenie przecinających się przezroczystych ścian (0.3.40) | Przezroczyste ściany, które się przecinają, są dzielone, żeby dało się je dobrze posortować. Wyglądają tak samo. | Sodium 0.6, clean-room |
| Asynchroniczny occlusion culling (0.3.36) | „Async Occlusion Culling” (Wydajność, domyślnie wyłączona). Przeszukiwanie widoczności sekcji działa na osobnym wątku, co przy dużym dystansie renderowania oszczędza kilka milisekund na klatkę. | pomysł z Nvidium `AsyncOcclusionTracker` (LGPL-3.0), własna implementacja |
| Rzadkie bufory geometrii terenu (0.3.37) | „Use Sparse Buffers” (Zaawansowane, domyślnie wyłączona). Bufory terenu rosną bez kopiowania i oddają nieużywaną pamięć sterownikowi. Wyszarzona, gdy sterownik nie ma `GL_ARB_sparse_buffer`. | pomysł z Nvidium `PersistentSparseAddressableBuffer` (LGPL-3.0), własna implementacja |
| Occlusion culling na GPU (0.3.38) | „GPU Occlusion Culling” (Wydajność, domyślnie wyłączona, wymaga OpenGL 4.3). Karta graficzna sprawdza, które sekcje są schowane za ścianami, wzgórzami i budynkami, i te są pomijane. | pomysł z Nvidium `TemporalTerrainRasterizer`, `SectionRasterizer` (LGPL-3.0), własna implementacja (odczyt na CPU zamiast mesh shaderów) |
| Occlusion culling na GPU bez odczytu na CPU (0.3.41) | „GPU Occlusion Culling” działa w całości na karcie graficznej, jeśli ta ma compute shadery i multi-draw-indirect, a wynik jest stary o jedną klatkę zamiast 1–2. | pomysł z Nvidium (LGPL-3.0), własna implementacja (compute shader i MDI zamiast mesh shaderów) |
| Szybsze wczytywanie bliskich chunków (0.3.44) | Wątki budujące chunki dostają tyle pracy, żeby starczyło jej na całą klatkę, więc widoczne chunki nie czekają w kolejce przy bezczynnych wątkach. | własna |
| Uproszczony pipeline światła Forge | Szybsze liczenie światła wierzchołków przy `experimentalForgeLightPipelineEnabled` w `forge-client.toml`. | Embeddium 1.0 `c5535166` |
| Pomijanie przezroczystych chmur | Chmury nie są renderowane, gdy tekstura chmur z paczki zasobów jest całkiem przezroczysta. | Sodium `414849bf` (LGPL) |
| Zgodność szybkich cząsteczek z innymi modami | Optymalizacja cząsteczek wyłącza się sama, gdy inny mod zmienia mixinem `SingleQuadParticle`. | Sodium `0373cc60`, clean-room |

<details>
<summary>Szczegóły techniczne</summary>

- **Culling z linią wzroku.** Dla każdej sekcji odwiedzonej przez przeszukiwanie widoczności liczony jest obszar, do którego może dotrzeć prosty promień z kamery tą samą drogą. Gdy droga skręca tak, że żaden promień nią nie przejdzie, sekcja nie jest przez nią odwiedzana. Metoda jest zachowawcza: sekcje są poszerzone o blok na modele wystające poza sekcję, a obszary z kilku dróg są łączone, więc nic widocznego nie znika. Test na 8 mln losowych promieni nie znalazł żadnego błędnie odrzuconego. Sodium podaje 8–13% mniej renderowanych sekcji. Kod: `RayWindow`.
- **Sprzętowe kopiowanie.** Używane, gdy gra kopiuje render target bez mieszania (np. główny obraz na koniec klatki). Wyłączenie: `mixin.features.render.compositing=false` w `config/embeddium-mixins.properties` (np. gdy paczka zasobów podmienia shader `blit_screen`).
- **Format wierzchołków.** Pozycje mają 20 bitów na oś zamiast 16 (1/32768 bloku zamiast 1/2048), a współrzędne tekstur 17 bitów zamiast 15. Bity pochodzą ze współrzędnych mapy światła, które potrzebują tylko 8 bitów. Pozycje są zaokrąglane zamiast obcinane i ograniczane do zakresu zamiast przewijania.
- **Sortowanie topologiczne.** Przy budowaniu sekcji powstaje graf „rysuj A przed B” dla każdej pary ścian, z których jedna może zasłonić drugą (z cullingiem tylnych ścian: część A jest przed płaszczyzną B, a część B za płaszczyzną A). Gdy graf nie ma cykli, jedna kolejność jest dobra z każdego miejsca. W pozostałych przy każdym sortowaniu liczą się tylko ściany widoczne z kamery i pary, które mogą się nakładać na ekranie, a pozostałe cykle są rozbijane od najdalszej ściany. Sekcje z ponad 1024 przezroczystymi ścianami są sortowane jak wcześniej. W losowych scenach wody złą kolejność miało 0 z 84 tys. nakładających się par (wcześniej 18–19), a na losowych ukośnych ścianach o połowę mniej niż wcześniej. Kod: `QuadOrderGraph`.
- **Dzielenie ścian.** Przy budowaniu sekcji (do 512 ścian) każda taka ściana jest cięta płaszczyzną drugiej, a pozycje, tekstury, kolor i światło są interpolowane. Najwyżej 256 dodatkowych ścian na sekcję. Kod: `QuadSplitter`.
- **Asynchroniczny culling.** Od 0.3.38 działa od razu bez przeładowania renderera. Wątek zapisuje tylko listę odwiedzonych sekcji, a listy renderowania i kolejki przebudowy są składane z niej na wątku renderu. Wynik jest rysowany klatkę później, dlatego przeszukiwanie używa poszerzonego frustum (tangens połowy kąta widzenia ×1,3), a przy składaniu każda sekcja jest jeszcze raz sprawdzana z aktualnym frustum. Bardzo szybki obrót kamery może przez klatkę pokazać lukę na krawędzi ekranu. Gdy aktywne są „flawless frames” (np. nagrywanie Replay Mod), wątek renderu czeka na wynik. F3 pokazuje czas przeszukiwania z dopiskiem „async” i czas składania. Kod: `AsyncOcclusionCuller`.
- **Rzadkie bufory.** Zmiana opcji przeładowuje renderer. Każdy region rezerwuje bufor `GL_ARB_sparse_buffer` o rozmiarze 16× początkowej pojemności, a sterownik daje pamięć tylko stronom (zwykle 64 KiB), na których leżą dane chunków. Obiekt bufora się nie zmienia (nie trzeba przebudowywać VAO), a strony zwolnione po rozładowaniu albo przebudowie chunków są oddawane sterownikowi raz na klatkę, co ogranicza fragmentację. Dopiero po zapełnieniu rezerwy bufor jest przenoszony do dwa razy większego. Rozszerzenia zwykle brakuje na starszych Intelach i części sterowników AMD na Windows. Przy włączonej opcji F3 („Geometry Pool”, „Index Pool”) pokazuje faktycznie zajętą pamięć, a nie zarezerwowaną. Na Mesa (zink) przy 122 MiB danych arena przeniosła bufor 2 razy zamiast 9, a po zwolnieniu chunków zajmowała 0,13 MiB zamiast 142 MiB. Kod: `SparseBufferPages`, `GlBufferArena`.
- **Occlusion culling na GPU (odczyt).** Działa od razu bez przeładowania renderera. Zaraz po narysowaniu nieprzezroczystego terenu klatki (bryły i cutout) karta rasteryzuje prostopadłościany wszystkich sekcji z listy renderowania względem bufora głębi, bez zapisu koloru i głębi. Fragment shader z `early_fragment_tests` oznacza w buforze SSBO sekcje, których prostopadłościan ma choć jeden widoczny piksel. Wynik jest odczytywany z fence'em, zwykle 1–2 klatki później (bez czekania na GPU), a sekcje bez widocznego piksela są pomijane. To łapie to, czego nie widzi przeszukiwanie grafu. Zasady ostrożności: ukryć można tylko sekcję sprawdzoną w najnowszym teście (obrót kamery nigdy nie pokazuje dziur), prostopadłościany są poszerzone o blok i o drogę kamery z 3 klatek, sekcje wokół kamery nie są testowane, a wynik jest odrzucany, gdy kamera odjechała dalej niż poszerzenie. Coś, co wyłania się zza rogu, może pojawić się klatkę lub dwie później. Wstrzymuje się przy „flawless frames” (np. Replay Mod), paczce shaderów i Nvidium. F3 pokazuje „GPU Occlusion: ukryte/sprawdzone”. Na Mesa za ścianą z otworem ukryte było 144 z 206 sekcji, a obraz był identyczny jak bez opcji. Kod: `GpuOcclusionCuller`.
- **Occlusion culling w całości na GPU.** Wymaga OpenGL 4.3 albo rozszerzeń `ARB_compute_shader` i `ARB_multi_draw_indirect`, też w kontekście 3.2, jaki dostaje gra. Każda sekcja ma stałe miejsce w buforze widoczności (numer regionu z `GpuSlotAllocator` × 256 + indeks sekcji), do którego test prostopadłościanów wpisuje numer klatki, w której sekcję było widać. Teren jest rysowany przez `glMultiDrawElementsIndirect`: przed każdym przejściem renderer buduje komendy wszystkich regionów naraz, a compute shader zeruje `instanceCount` komend sekcji, których nie było widać. CPU nie czeka na GPU, a przejścia cutout i przezroczyste w tej samej klatce używają już testu z niej. Zasady ostrożności są te same. Starsze karty bez compute shaderów dalej używają odczytu z fence'em. F3 pokazuje „GPU Occlusion: GPU-driven, N sections tested, M draws checked”. Na Mesa (llvmpipe, też z `MESA_GL_VERSION_OVERRIDE=3.3`) za ścianą z otworem GPU ukryło 131 z 201 komend rysowania, a zrzut ekranu był identyczny co do piksela jak bez opcji. Kod: `GpuCulledDrawCommands`, `GpuOcclusionCuller`.
- **Kolejka budowania chunków.** Zadania są wydawane raz na klatkę, a limit wynosił 2 na wątek, przez co wątki przez większość klatki stały bezczynnie. Teraz limit wynika ze zmierzonego czasu budowy sekcji i długości ostatniej klatki (od 2 do 16 zadań na wątek).
- **Pipeline światła Forge.** Embeddium liczy światło wierzchołków bezpośrednio na swoim quadzie, wywołując obliczenia Forge, zamiast budować dla każdego quada `BakedQuad` i przechwytywać wynik sztucznym vertex consumerem. Forge 43 nie ma do tego API, więc metody są wywoływane przez mixin invoker (`QuadLighterAccessor`).
- **Szybkie cząsteczki.** Wymuszenie: `-Dembeddium.forceFastParticles=true`.

</details>

### Poprawki błędów i zgodność z modami

| Zmiana | Co daje | Źródło |
|---|---|---|
| Render pass modeli wielowarstwowych | Bloki z nakładanymi teksturami nie renderują już złej warstwy na wierzchu. | Embeddium 1.21 |
| Mniej konfliktów mixinów | Wyższy priorytet mixinu `ShaderInstance`. | Embeddium 1.21 |
| Odporne wykrywanie karty graficznej | Błąd wykrywania karty graficznej nie wywala już gry przy starcie. | Sodium `7c53462d` (LGPL) |
| Wykrywanie kart na Windows przez D3DKMT | Szybszy start i dokładne rozpoznanie sterownika OpenGL każdej karty, zamiast OSHI/WMI. | Sodium `87f165a5`, `7d14b23b` (LGPL) |
| Crash przy budowaniu chunków (0.3.33) | Naprawiony crash przy modelach Fabric Rendering API, gdy w paczce są klasy Indigo (w Valhelsii np. przy szybach). | własna |
| Przycisk „Video Settings...” (0.3.33) | Po ekranie ustawień Embeddium nie otwiera się już od razu ekran vanilla. | własna |
| Wejście na serwery bez Embeddium (0.3.34) | Serwery bez Embeddium nie odrzucają już połączenia z błędem „mismatched mod list”. | własna |
| Crash ustawień wideo przez logo moda (0.3.35) | Mody z `logoFile` w podfolderze (np. SodiumExtras, SodiumDynamicLights) nie wywalają już zakładek ustawień; dostają zastępcze logo. | własna |
| Entity culling przy modzie EntityCulling (0.3.35) | Gdy zainstalowany jest EntityCulling, własny entity culling Embeddium jest zawsze wyłączony (opcja wyszarzona), żeby oba mody nie ukrywały tych samych obiektów. | własna |
| Bloki Create z Flywheel (0.3.35) | Bloki rysowane instancjonowaniem (np. zakręty torów, wały, koła zębate Create) znów są widoczne. | własna |
| Bloki ze śniegiem z Snow! Real Magic (0.3.35) | Zaśnieżone półpłytki, schody i płoty znów się rysują i nie robią już „x-raya” do jaskiń. | własna |
| Połączone tekstury z Connectedness (0.3.35) | Połączone tekstury (np. szkła) znów działają. | własna |
| Biomy dla Connectedness (0.3.35) | Połączone tekstury ograniczone do biomów (`biomes=` w paczkach zasobów) znów działają. | własna |
| Świecące tekstury i nakładki z Connectedness (0.3.43) | Świecące tekstury (`_e`) z paczek zasobów znów świecą, zamiast być ciemne i mieć nieprzezroczyste tło, a barwione nakładki mają właściwy kolor. | własna |
| Kolory na brzegach tekstur z przezroczystością (0.3.43) | Przy włączonych mipmapach przezroczyste piksele dostawały średni kolor z zamienionym czerwonym i niebieskim, co mogło barwić brzegi z daleka. | własna |
| Fusion 1.3.18 (0.3.42) | Gra znów uruchamia się z Fusion, a jego połączone tekstury, kolorowanie tekstur i modyfikatory modeli bloków działają w świecie i na przedmiotach. | własna |
| Spadające bloki z Reforgium (0.3.43) | Spadający żwir i piasek nie wywalają już gry (`NoSuchMethodError: LightDataAccess.get`), gdy zainstalowane jest Reforgium. | własna |
| Woda przy dużym spadkoroślu (0.3.39) | Koniec z dziurami w wodzie wokół zalanego dużego spadkorośla (obejście MC-227038). | pomysł z Sodium `5088562` (PolyForm), kod własny |
| Czytelny błąd przy złej wersji | `mods.toml` wymaga `minecraft [1.19.2]` i `forge [43.3.8,)`, więc zła wersja daje komunikat zamiast crasha. | własna |

<details>
<summary>Szczegóły techniczne</summary>

- **D3DKMT.** Wersja sterownika NVIDIA jest odczytywana z pliku `nvoglv64.dll`, a nie tylko z napisu wersji OpenGL. Dostosowane do LWJGL 3.3.1 z 1.19.2. Gdy D3DKMT zawiedzie albo nic nie znajdzie, Embeddium wraca do OSHI, a nieznany sterownik jest rozpoznawany po nazwie karty. Linux działa jak wcześniej (PCI w `/sys`).
- **Crash przy budowaniu chunków.** Na 1.19.2 nie ma obsługi Fabric Rendering API, a Embeddium mimo to próbował renderować modele FRAPI, gdy w paczce były klasy Indigo. Takie modele idą teraz zwykłą ścieżką.
- **Serwery bez Embeddium.** Kanał sieciowy testów w grze (`embeddium:gametests`) rejestrował się też w normalnej grze. Nie jest już ładowany poza testami, a brak kanału po drugiej stronie jest akceptowany.
- **Create / Flywheel.** Flywheel 0.6 dowiaduje się o blokach rysowanych instancjonowaniem tylko z przebudowy chunka, przez mixin do klasy Rubidium, której Embeddium już nie ma. Embeddium przekazuje je teraz Flywheelowi sam (API 0.6.9+ i 0.6.8).
- **Snow! Real Magic.** Rysuje zaśnieżone bloki przez mixin do klasy Rubidium, której Embeddium już nie ma. Takie bloki nie rysowały się wcale, a mimo to zasłaniały sąsiednie ściany, stąd „x-ray”. Embeddium wywołuje teraz renderowanie Snow! Real Magic sam.
- **Connectedness.** Connectedness (port Continuity) rysuje połączone tekstury przez Fabric Rendering API z moda Reforgium, który podpina się pod klasy Rubidium, których Embeddium już nie ma. Embeddium uruchamia teraz takie modele samo, przez publiczne API FRAPI, i rysuje ich czworokąty zwykłą ścieżką.
- **Biomy dla Connectedness.** Connectedness odczytuje biom bloku podczas budowania chunka przez metodę `WorldSlice.getBiomeAccess()` z Rubidium, szukaną refleksją. Embeddium ma teraz tę metodę i zwraca biom z kopii danych chunka.
- **Materiały Connectedness.** Ściany budowane przez Fabric Rendering API mają materiał (warstwa renderowania, świecenie, brak cieniowania, brak ambient occlusion). Renderer w Reforgium gubi go przy kopiowaniu ściany i pomija większość przy zamianie na zwykłą ścianę, więc Embeddium samo go teraz przenosi, a kolory wierzchołków zamienia z ARGB na ABGR.
- **Fusion.** Fusion jest budowany pod oficjalne Embeddium 0.3.18.1. Embeddium znów ma to, czego wymagają jego mixiny: klasę `me.jellysquid.mods.sodium.client.util.color.ColorARGB`, pole `WorldSlice.world` typu `Level` i wywołanie `ModelQuadView.getColor` w `ItemRenderer.renderQuadList`. Mixin Fusion do terenu celuje w klasę, której już nie ma, więc Embeddium robi to samo (losowe przesunięcia dodanych modeli, kolorowanie według tekstury). Wpis `@Mixin target ...pipeline.BlockRenderer was not found` od Fusion w logu jest nieszkodliwy.
- **Reforgium.** Reforgium samo rysuje spadające bloki i bloki przesuwane tłokami, a o światło pyta Embeddium metodami zwracającymi `long`, jak w Rubidium i oficjalnym Embeddium 0.3.18.1. Embeddium 0.3.31 i nowsze zwraca `int`. Gdy Reforgium jest zainstalowane, Embeddium ma teraz obie wersje, więc `ambient-occlusion-mode=vanilla` w `config/reforgium-renderer.properties` nie jest potrzebne.
- **Duży spadkorośl.** Był rejestrowany jako blok zasłaniający, choć liść zakrywa tylko część bloku, więc ściany sąsiadów były pomijane. Nie zasłania już sąsiednich ścian (nie zmienia to światła). Wyłączenie: `mixin.workarounds.big_dripleaf_occlusion=false` w `config/embeddium-mixins.properties`.

</details>

### Opcje i interfejs

| Zmiana | Co daje | Źródło |
|---|---|---|
| „Use Smooth Entity Lighting” | Nowa opcja (Jakość, domyślnie wyłączona). Oświetlenie bytów i obrazów zmienia się płynnie przy przechodzeniu między blokami. | Embeddium 1.16.5 |
| „Chunk Fade-In” | Nowa opcja (Jakość, domyślnie wyłączona), odpowiednik „Chunk Fade In Quality” z Rubidium Extra (Valhelsia miała tam FANCY). Nowo wczytane chunki wyłaniają się z koloru mgły: Fast to krótkie liniowe przejście (0,3 s), Fancy dłuższe i wygładzone (0,75 s). Działa tylko przy pierwszym zbudowaniu sekcji, więc stawianie bloków niczego nie miga. Gdy opcja jest wyłączona, shader terenu jest taki sam jak wcześniej. | własna, wzorowana na Rubidium Extra |
| „Use Spherical Fog” (0.3.39) | Nowa opcja (Jakość, domyślnie wyłączona). Mgła na granicy zasięgu renderowania jest liczona po prawdziwej odległości od kamery, więc przy patrzeniu w górę i w dół (np. z góry, w wąwozie) nie widać płaskiej „ściany” mgły. Teren daleko nad i pod graczem zanika trochę wcześniej. Mgła pod wodą i w lawie się nie zmienia. | pomysł z Sodium `84488d8` (PolyForm), kod własny (uniform `u_FogShape` w `ChunkShaderFogComponent`) |
| „Chunk Updates” (0.3.40) | Trzy tryby (Wydajność) zamiast „Always Defer Chunk Updates”: **Always Defer** (domyślny, jak wcześniej włączony przełącznik), **Defer One Frame** (zmiany bloków i sortowanie w pobliżu gracza pojawiają się najwyżej klatkę później, bez zatrzymywania klatki, która je zleciła) i **Never Defer** (jak wcześniej wyłączony przełącznik). Stare ustawienie jest przejmowane i dalej zapisywane, więc starsze wersje Embeddium czytają to samo. | Sodium 0.6 „Chunk Updates”, clean-room |
| Tryb edycji suwaków | Enter na zaznaczonym suwaku włącza tryb edycji (suwak dostaje obwódkę), w którym wartość zmieniają też strzałki góra/dół. Shift + kółko myszy nad suwakiem zmienia wartość o jeden krok, samo kółko dalej przewija stronę. Strzałki lewo/prawo działają jak wcześniej. | TexTrue's Embeddium Options (MIT, `licenses/rso.txt`) |
| Więcej statystyk w F3 | Liczba widocznych sekcji (w tym z geometrią) i regionów oraz czas przejścia BFS widoczności (ostatni i średni), obok istniejącej linii z pamięcią GPU na geometrię terenu. Ułatwia szukanie przyczyn spadków FPS w dużych paczkach. | pomysł z Nvidium |
| Ukryta zakładka „Shader Packs...” | Zakładka paczek shaderów (Oculus/Iris) nie pojawia się w ustawieniach wideo (`ENABLE_SHADER_PACK_BUTTON` w `EmbeddiumVideoOptionsScreen`). | własna |

### Build, testy i wydania

| Zmiana | Co daje | Źródło |
|---|---|---|
| Forge 43.3.8 | Build pod wersję Forge używaną przez Valhelsię 5.3.0. | własna |
| Build bez BrandonsCore | Mixin kompatybilności z BrandonsCore wskazuje klasę po nazwie (`@Pseudo`), więc build nie potrzebuje już jara BrandonsCore dla 1.20.1 ani mavena covers1624. | własna |
| CI dla pull requestów | Testy w grze i jar jako artefakt także dla pull requestów. | własna |
| `compat-test` | Testy w grze z modami z Valhelsii 5 (Create 0.5.1.a + Flywheel 0.6.8.a, Immersive Engineering, Supplementaries + Moonlight, Quark + AutoRegLib) w wersjach 1.19.2 Forge z Modrinth, przypiętych po ID wersji. Nowsze Create wymaga Flywheela 0.6.9+, który jest tylko wewnątrz jara Create i nie działa w środowisku dev. Uruchamiane są tylko testy Embeddium, a przy błędzie ładowania test kończy się od razu i pokazuje przyczynę w adnotacji. Lokalnie: `./gradlew runGameTestCiClient -Pembeddium.compat_test`. | własna |
| `compat-test` z modami dodatkowymi | Buduje też SodiumExtras i SodiumDynamicLights (gałąź `main`, przy ręcznym uruchomieniu można podać inne) dla 1.19.2 na jarze tego Embeddium (`.github/scripts/build-extra-mod.sh`) i uruchamia testy w grze razem z nimi i z modami Valhelsii. | własna |
| Stabilne testy w grze (0.3.39) | Testy zaczynają się dopiero, gdy klient ma gotowe wszystkie chunki pod obszarami testów (najwyżej 60 s), a czekanie w teście przez `managedBlock` pozwala serwerowi dalej obsługiwać pakiety. Wcześniej ostatni test losowo kończył się błędem „not built”. Przy przekroczeniu czasu log pokazuje stan każdej niezbudowanej sekcji i jej sąsiadów. | własna |
| Automatyczne wydania | Gdy na `19.2/modernized` trafi nowa `mod_version`, CI buduje jar release, uruchamia testy w grze i samo tworzy tag `<wersja>-mc1.19.2` oraz GitHub Release. Merge bez zmiany wersji niczego nie wydaje. Tak samo działają SodiumExtras, SodiumDynamicLights (`main`) i Nvidium (`19.2/forge`), w pliku `auto-release.yml`. | własna |
| Wydania z tagów | Wypchnięcie taga (np. `0.3.33-mc1.19.2`) buduje jar release bez sufiksu beta, uruchamia testy w grze i tworzy GitHub Release z jarem. Workflow można też uruchomić ręcznie dla istniejącego taga. Stary krok `publishMods` (publikacja oryginału na CurseForge/Modrinth) został usunięty. | własna |

## Propozycje

Przegląd z 20.12.2026: repozytoria projektu (Embeddium 1.21/1.0, Sodium, Nvidium, SodiumExtras, SodiumDynamicLights, EntityCulling) oraz podobne mody. Wszystkie poprawki z gałęzi Embeddium `20.1/forge` i `21.1/neoforge`, które dotyczą 1.19.2, już tu są. Kod z modów na licencji zgodnej z LGPL-3.0 (LGPL, MIT, ISC) można przenieść z zachowaniem licencji, z pozostałych bierzemy tylko pomysł.

**Brak otwartych propozycji.** Wszystko zostało zrobione (patrz [Co się zmieniło](#co-się-zmieniło)) albo odłożone lub celowo pominięte (patrz niżej).

- **Embeddium**: wszystko zrobione albo pominięte.
- **SodiumExtras**: ukrywanie JEI (także EMI) i przełączniki z Sodium Extra są w SodiumExtras 2.1.0 ([PR #5](https://github.com/Retried/SodiumExtras/pull/5)), a szybkie skrzynie i łóżka są pominięte.
- **SodiumDynamicLights, EntityCulling, Nvidium**: nic nowego. SodiumDynamicLights ma już źródła światła z plików JSON w formacie LambDynamicLights, EntityCulling dla 1.19.2 ma tick culling, a z Nvidium zostało tylko rysowanie przez `glMultiDrawElementsIndirect` (już zrobione).

## Odłożone i celowo pominięte

Sprawdzone i świadomie niewprowadzone, bo w 1.19.2 są niepotrzebne, niemożliwe albo szkodliwe. Pozycje dotyczące shaderów są **odłożone**: na razie nie robimy nic, co dotyczy paczek shaderów, i wrócimy do tego później.

| Propozycja | Źródło | Powód |
|---|---|---|
| **Odłożone (shadery, trudna):** port Oculusa 1.19.2 na wewnętrzne API Embeddium (Sodium 0.5), wzorowany na wsparciu Embeddium w Oculusie 1.6.15+ dla 1.20.1 | Oculus (LGPL-3.0) | Bez tego Valhelsia z Embeddium nie ma shaderów. |
| **Odłożone (shadery, łatwa):** włączyć z powrotem zakładkę „Shader Packs...” (`ENABLE_SHADER_PACK_BUTTON = true`) | własna | Zależy od portu Oculusa. |
| **Odłożone (shadery, średnia):** dopasować zakres wersji Oculusa w `mods.toml` (dziś `(1.6.15,)`) do sportowanego Oculusa | własna | Zależy od portu Oculusa. |
| **Odłożone (shadery, średnia):** dodać Oculusa i paczkę shaderów z Valhelsii (Complementary) do testu `compat-test` | własna | Zależy od portu Oculusa. |
| **Odłożone (shadery, łatwa):** sprawdzić optymalizację render passów z aktywnymi shaderami (dziś jest wtedy wyłączona przez `ShaderModBridge`) | własna | Zależy od portu Oculusa. |
| Opcja „Block Transparency Limits” | Sodium 0.6 (wg wcześniejszej propozycji) | Nie znaleźliśmy opisu takiej opcji w Sodium 0.6, a kodu Sodium nie czytamy. Limity sortowania i dzielenia ścian (1024 ściany na graf, 512 na dzielenie, 256 nowych ścian) są stałymi w kodzie, bez osobnej opcji. Sortowanie wyłącza dalej „Use Translucent Face Sorting”. |
| Sprawdzanie bytów z frustum przed widocznymi sekcjami | Sodium `aa9d23a` (PolyForm) | Na 1.19.2 już tak jest: `EntityRendererMixin` wywołuje sprawdzanie sekcji dopiero po teście frustum z vanilla, więc byty za kamerą (także bardzo duże) są odrzucane tanim testem. Zmieniony tylko nieaktualny komentarz `TODO` w `SodiumWorldRenderer.isEntityVisible`. |
| Nowe API opcji z Embeddium 1.0 | Embeddium 1.0 | To głównie przeniesienie tych samych klas opcji z `me.jellysquid.mods.sodium.client.gui.options` do `org.embeddedt.embeddium.api.options`. Na 1.19.2 zepsułoby to wszystkie dodatki zbudowane pod obecne API (w tym SodiumExtras i SodiumDynamicLights), a nie daje nowych możliwości: zdarzenia `OptionGUIConstructionEvent`, `OptionPageConstructionEvent` i `OptionGroupConstructionEvent` już tu są. |
| Pozycje w vertex buffer writerze | Embeddium 1.21 | Poprawiany kod (API `BufferBuilder` z 1.21) nie istnieje w 1.19.2. |
| Flush chunk vertex consumerów | Embeddium 1.21 | Poprawiany kod nie istnieje w 1.19.2. |
| Culling bytów na smyczy | Embeddium 1.21 | Poprawiany kod nie istnieje w 1.19.2. |
| Wbudowanie EntityCulling | [Retried/EntityCulling](https://github.com/Retried/EntityCulling) | Licencji „tr7zw Protective License” z zakazem użycia komercyjnego nie da się połączyć z LGPL-3.0. Zostaje osobnym modem. |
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
| Szybkie skrzynie i łóżka (w SodiumExtras) | Rubidium Extra, FastChest (MIT) | Pokryte przez Enhanced Block Entities 0.13.3 zainstalowany w paczce (rysuje skrzynie, łóżka, znaki, dzwony i shulkery jako modele bloków). Dwa mody podmieniające te same bloki by się gryzły. |

## Budowanie i testy

- `./gradlew build` buduje jar (wymaga JDK 17).
- `./gradlew runGameTestCiClient` uruchamia automatyczne testy w grze (na serwerze bez monitora przez `xvfb-run`).
- GitHub Actions na każdym pushu i pull requeście budują moda, uruchamiają testy w grze i udostępniają jar jako artefakt. Workflow można też uruchomić ręcznie.

---

## Oryginalny opis Embeddium

Oryginalny opis autora Embeddium (po angielsku) jest w [angielskiej wersji tego pliku](README.md#original-embeddium-description).
