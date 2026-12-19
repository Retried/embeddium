<img src="src/main/resources/icon.png" width="128">

# Embeddium

> [!NOTE]
> **To jest fork Embeddium przygotowany pod Minecraft 1.19.2 i paczkę Valhelsia 5 (5.3.0).**
> Nie jest wspierany przez autora Embeddium (embeddedt) ani przez CaffeineMC. Błędy z tej wersji zgłaszaj w [Issues tego repozytorium](https://github.com/Retried/embeddium/issues).

## O tym forku

| | |
|---|---|
| Minecraft | 1.19.2 |
| Forge | 43.3.8 (wersja używana przez Valhelsię 5.3.0) |
| Wersja moda | 0.3.32 |
| Gałąź | `19.2/valhelsia` (bazuje na `19.2/modernized` z Embeddium 0.3.31) |
| Licencja | LGPL-3.0, tak jak oryginał |

Cel: przenieść do 1.19.2 najnowsze poprawki z gałęzi Embeddium dla 1.21 oraz bezpieczne poprawki z Sodium, bez psucia kompatybilności z modami z Valhelsii.

### Instalacja w Valhelsii 5

1. Pobierz jar z [Releases](https://github.com/Retried/embeddium/releases) albo z artefaktów najnowszego zielonego runu w zakładce [Actions](https://github.com/Retried/embeddium/actions) (artefakt `Embeddium` lub `Embeddium-PR`). Użyj pliku bez `-slim` i `-sources`.
2. Wrzuć go do folderu `mods`. Jeśli w paczce jest Rubidium, usuń go, bo Embeddium go zastępuje.
3. Usuń też **Oculus** i **Rubidium Extra** (patrz niżej).

4. **EntityCulling** zostaw jako osobny mod (wersja 1.19.2 Forge jest w forku [Retried/EntityCulling](https://github.com/Retried/EntityCulling)). Jego kod jest na licencji „tr7zw Protective License” z zakazem użycia komercyjnego, której nie da się połączyć z LGPL-3.0, więc nie jest wbudowany w Embeddium.

### Znane ograniczenia w Valhelsii 5

Valhelsia 5 zawiera Rubidium, Rubidium Extra i Oculus (z paczkami shaderów). Embeddium 0.3 bazuje na Sodium 0.5, a Rubidium 0.6 na Sodium 0.4, więc mody pisane pod wnętrze Rubidium nie działają z Embeddium:
- **Oculus** dla 1.19.2 kończy się na wersji 1.6.9a i odwołuje się do klas Rubidium, których w Embeddium nie ma (np. `gl.compile.ChunkBuildContext`). Embeddium celowo blokuje Oculusa starszego niż 1.6.15, a taki istnieje tylko dla 1.20.1. Na 1.19.2 Embeddium oznacza więc brak shaderów.
- **Rubidium Extra** (ostatnia wersja 0.4.19 dla 1.19.2) też jest pisany pod Rubidium i najpewniej nie zadziała.

### Budowanie i testy

- `./gradlew build` buduje jar (wymaga JDK 17).
- `./gradlew runGameTestCiClient` uruchamia automatyczne testy w grze (na serwerze bez monitora przez `xvfb-run`).
- GitHub Actions na każdym pushu i pull requeście budują moda, uruchamiają testy w grze i udostępniają jar jako artefakt. Workflow można też uruchomić ręcznie.

## Zmiany względem oryginalnego Embeddium 0.3.31 (1.19.2)

Przeniesione z gałęzi Embeddium dla 1.21:
- Poprawka render passa przy modelach wielowarstwowych. Bloki z nakładanymi teksturami nie renderują już złej warstwy na wierzchu.
- Adaptacyjne czekanie CPU na GPU (render-ahead fencing). Zastępuje wczesne sprawdzanie sterowników Intel Gen7, które zostało usunięte.
- Bufory meshy chunków rosną tylko tyle, ile trzeba, co zmniejsza zużycie pamięci.
- Wyższy priorytet mixinu `ShaderInstance`, więc mniej konfliktów z innymi modami.

Przeniesione z Sodium (kod z okresu licencji LGPL):
- Błąd wykrywania karty graficznej nie wywala już gry przy starcie.

Inne:
- Build pod Forge 43.3.8, wersja 0.3.32.
- `mods.toml` wymaga `minecraft [1.19.2]` i `forge [43.3.8,)`, więc zła wersja daje czytelny komunikat zamiast crasha.
- Mixin kompatybilności z BrandonsCore wskazuje klasę po nazwie (`@Pseudo`), więc build nie potrzebuje już jara BrandonsCore dla 1.20.1 ani mavena covers1624.
- CI: testy w grze i jar jako artefakt dla pull requestów.
- Chmury nie są renderowane, gdy tekstura chmur z paczki zasobów jest całkiem przezroczysta (z Sodium `414849bf`, LGPL).
- Optymalizacja renderowania cząsteczek wyłącza się sama, gdy inny mod modyfikuje mixinem `SingleQuadParticle`, żeby jego zmiany działały. Napisane od zera na podstawie samego opisu problemu z Sodium `0373cc60` (PolyForm). Wymuszenie: `-Dembeddium.forceFastParticles=true`.
- Moduł paczek shaderów jest wyłączony: zakładka „Shader Packs...” (otwierająca Oculusa/Iris) nie pojawia się w ustawieniach wideo (`ENABLE_SHADER_PACK_BUTTON` w `EmbeddiumVideoOptionsScreen`). Wszystkie propozycje związane z shaderami są na liście odłożonych.
- Nowa opcja „Use Smooth Entity Lighting” (Jakość w ustawieniach wideo, domyślnie wyłączona), przeniesiona z gałęzi Embeddium 1.16.5. Oświetlenie bytów i obrazów zmienia się płynnie przy przechodzeniu między blokami.
- Test zgodności w CI (`compat-test`): testy w grze z modami z Valhelsii 5 (Create 0.5.1.f + Flywheel 0.6.8.a, Immersive Engineering, Supplementaries + Moonlight, Quark + AutoRegLib) w wersjach 1.19.2 Forge z Modrinth. Lokalnie: `./gradlew runGameTestCiClient -Pembeddium.compat_test`.
- Wydania: wypchnięcie taga (np. `0.3.32`) buduje jar release bez sufiksu beta, uruchamia testy w grze i tworzy GitHub Release z jarem. Workflow można też uruchomić ręcznie dla istniejącego taga. Stary krok `publishMods` (publikacja na CurseForge/Modrinth oryginału) został usunięty.

Pominięte, bo poprawiany kod nie istnieje w 1.19.2: pozycje w vertex buffer writerze (API `BufferBuilder` z 1.21), flush chunk vertex consumerów i culling bytów na smyczy.

## Propozycje dalszych zmian

### Z Embeddium

| Trudność | Propozycja |
|---|---|
| Trudna | Zamiennik Rubidium Extra dla Embeddium 1.19.2 (dynamiczne światło, FPS counter, zanikanie chunków itd.) albo warstwa zgodności. |
| Trudna | Wybrane funkcje Embeddium 1.0 (1.21), np. nowe API opcji i uproszczony pipeline światła Forge. Wymagają dużego przepisania pod API Forge 1.19.2. |

### Z Sodium

**Ograniczenie licencyjne.** Sodium od wersji 0.6 jest na licencji PolyForm Shield 1.0.0, której nie da się łączyć z LGPL-3.0. Na gałęzi `1.20.1/stable-0.5` dotyczy to wszystkiego od 21.02.2025. Kod z tego okresu nie może trafić do tego forka. Można najwyżej przeczytać opis problemu i napisać rozwiązanie od zera, bez kopiowania kodu (clean-room). Kod sprzed zmiany licencji (LGPL) można przenosić normalnie.

Sprawdzone i niepotrzebne (propozycje średnie):
- Tekstury chmur o dowolnych wymiarach (`05010af9`): renderer chmur Embeddium już zawija współrzędne przez `floorMod` dla dowolnej szerokości i wysokości.
- Wyładowywanie chunków bez opóźnienia (`496b3c85`): Embeddium 1.19.2 usuwa chunk z renderera od razu po pakiecie „forget chunk” i po `ClientLevel.unload`, więc nie ma tu opóźnienia.
- Kolejność bitmaski cullingu bytów (`8cd9dc9e`): renderer modeli bytów w Embeddium 1.19.2 nie ma cullingu ścian przez bitmaskę, więc nie ma czego poprawiać.

Sprawdzone i niepotrzebne: rozpoznawanie Prism Launchera (`704c31e8`) poprawia komunikat sprawdzania wersji LWJGL, którego Embeddium 1.19.2 nie ma, a Intel Xe (`4390faed`) dotyczy rozpoznawania kart po nazwie sterownika (`ig12icd` itd.). Embeddium rozpoznaje dostawcę po nazwie i identyfikatorze PCI (`0x8086`), więc karty Intel Xe już są wykrywane.

Już sprawdzone: większość poprawek LGPL z Sodium 0.5.x Embeddium 1.19.2 ma we własnej wersji (przestawianie quadów wody, granice tablic kolorów biomów, eliminacja ukrytych ścian, frustum culling poza wysokością świata, obsługa efektów wymiaru dla chmur). Poprawka chmur w trybie Fabulous dotyczy tylko 1.20.5+.

| Trudność | Propozycja | Źródło w Sodium | Licencja |
|---|---|---|---|
| Trudna | Wykrywanie kart przez D3DKMT na Windows zamiast OSHI (szybciej i dokładniej). Ok. 1200 linii natywnych wywołań Windows; nie da się tego przetestować w CI na Linuksie, więc przeniesione do trudnych | `87f165a5`, `7d14b23b` | LGPL |
| Trudna | Occlusion culling sekcji oparty na kątach patrzenia (mniej renderowanych chunków) | `fd6bfc67` | PolyForm, tylko clean-room |
| Trudna | Nieprzechowywanie światła otoczenia w cache światła ścian | `e23db9e2` | PolyForm, tylko clean-room |
| Trudna | Sprzętowe kopiowanie przy blitach render targetów | `27d96446` | PolyForm, tylko clean-room |
| Trudna | Nowy, mniejszy format wierzchołków z Sodium 0.6 | `efb11d8e` | PolyForm, tylko clean-room |

### Z dodatkowych repozytoriów

Przejrzane forki: [SodiumDynamicLights](https://github.com/Retried/SodiumDynamicLights), [SodiumExtras](https://github.com/Retried/SodiumExtras) i [TexTrue's Embeddium Options](https://github.com/Retried/textrues-embeddium-options). Wszystkie trzy są na licencji **MIT**, którą można łączyć z LGPL-3.0, jeśli zostawi się informację o autorach i licencji (tak jak już jest z `licenses/rso.txt`).

Razem odpowiadają one za funkcje Rubidium Extra, którego Valhelsia 5 używa, a który nie działa z Embeddium. Dynamiczne światło i dodatki najlepiej wypuścić jako **osobne mody dla 1.19.2**, a nie wbudowywać w Embeddium. Embeddium zostaje wtedy czystym modem wydajnościowym, a paczka dostaje zamiennik Rubidium Extra.

| Trudność | Propozycja | Repozytorium | Licencja |
|---|---|---|---|
| Łatwa | Tryb edycji suwaków w ekranie opcji: po kliknięciu wartość zmienia się strzałkami, co ułatwia precyzyjne ustawianie. Embeddium ma już resztę GUI z tego moda (zakładki, wyszukiwarkę, przycisk paczek shaderów) i oznacza ten mod jako niekompatybilny, więc brakuje tylko tej funkcji. | textrues-embeddium-options (`MixinSliderControlElement`) | MIT |
| Łatwa | Przenieść ustawienia z `rubidium_extras.toml` w Valhelsii (wysokość chmur, mgła, pełny ekran bez ramki, licznik FPS, dystans bytów) do `sodiumextras-client.toml`, żeby po zamianie modów paczka wyglądała tak samo. | SodiumExtras + config Valhelsii | MIT |
| Średnia | Wersja SodiumExtras dla 1.19.2 Forge: licznik FPS, pełny ekran bez ramki, wyłączanie mgły i cienia czcionki, wysokość chmur, culling bytów i block entities po odległości, True Darkness. Projekt ma już cel `1.20.1-forge` (Forge legacy) zbudowany na Embeddium 0.3, więc trzeba dodać `versions/1.19.2-forge` i dopasować różnice API 1.19.2 → 1.20.1. | SodiumExtras | MIT |
| Średnia | Wersja SodiumDynamicLights dla 1.19.2 Forge: dynamiczne światło od pochodni w ręce, płonących bytów, TNT itd. Mixiny do Sodium celują w `me.jellysquid...LightDataAccess` i `FlatLightPipeline`, które Embeddium 0.3 na 1.19.2 ma pod tymi samymi nazwami. Do zrobienia jak wyżej: nowy cel `1.19.2-forge` i różnice API świata. | SodiumDynamicLights | MIT |
| Średnia | Strony ustawień obu modów przez wbudowane API Embeddium (`OptionGUIConstructionEvent`) zamiast osobnego Sodium Options API, którego nie ma w repo i które trzeba budować lokalnie. Wtedy na 1.19.2 nie jest potrzebna żadna dodatkowa biblioteka. | SodiumExtras, SodiumDynamicLights | MIT |
| Średnia | Testy w CI (`compat-test`) rozszerzone o te dwa mody, żeby wyłapać konflikty mixinów z Embeddium. | to repo | — |

### Z Nvidium

Przejrzany fork [nvidium](https://github.com/Retried/nvidium), alternatywny backend renderowania terenu dla Sodium oparty na mesh shaderach NVIDIA (wymaga karty GTX 16xx / RTX, czyli Turing lub nowszej). Licencja **LGPL-3.0**, taka sama jak Embeddium, więc kod można przenosić z zachowaniem informacji o autorach. Najbliższa Embeddium 1.19.2 jest gałąź `sodium_0.5` (Fabric, Sodium 0.5, te same klasy co Embeddium 0.3). Nowsze gałęzie (Sodium 0.8–0.9, MC 26.x) różnią się zbyt mocno.

Sam silnik Nvidium (mesh shadery, `GL_NV_mesh_shader`) działa tylko na kartach NVIDIA, więc nie może zastąpić zwykłego renderera. Poniżej pomysły, z których część da się wykorzystać na każdej karcie.

| Trudność | Propozycja | Źródło w Nvidium | Uwagi |
|---|---|---|---|
| Łatwa | Więcej statystyk w F3: czas przejścia BFS widoczności, liczba widocznych sekcji, zajęta pamięć GPU na geometrię terenu. Ułatwia diagnozowanie spadków FPS w dużych paczkach. | `config/StatisticsLoggingLevel`, `NvidiumWorldRenderer` | Embeddium ma już własne linie F3 (`RenderSectionManager.getDebugStrings`), wystarczy je rozszerzyć. |
| Trudna | Asynchroniczny occlusion culling: przejście BFS po sekcjach na osobnym wątku zamiast na wątku renderu. Daje więcej FPS przy dużym dystansie renderowania. | `managers/AsyncOcclusionTracker` (≈240 linii, na klasach Sodium 0.5: `OcclusionCuller`, `RenderSection`) | Widoczność jest wtedy o klatkę opóźniona, co może dawać krótkie „dziury” przy szybkim obrocie kamery. Wymaga starannej synchronizacji z kolejką przebudowy chunków. |
| Trudna | Nvidium jako opcjonalny backend dla kart NVIDIA w Valhelsii: osobny mod, port gałęzi `sodium_0.5` z Fabric na Forge 1.19.2 i Embeddium. Embeddium ma już haki na Nvidium (`ShaderModBridge.isNvidiumEnabled`, wyłączanie sortowania przezroczystości). | cała gałąź `sodium_0.5` | Tylko karty NVIDIA Turing+. Nie działa z shaderami, ale shadery są i tak odłożone. |
| Trudna | Bufory geometrii terenu na rzadkich buforach (`GL_ARB_sparse_buffer`) zamiast jednego dużego bufora z areną: mniejsza fragmentacja i rzadsze realokacje przy dużym dystansie. | `gl/buffers/PersistentSparseAddressableBuffer`, `util/SegmentedManager` | Rozszerzenie nie jest dostępne wszędzie (np. starsze Intele), więc trzeba zostawić obecną ścieżkę jako zapasową. |
| Trudna | Occlusion culling na GPU: rasteryzacja prostopadłościanów sekcji do bufora głębi z poprzedniej klatki i rysowanie tylko widocznych (w Nvidium przez mesh shadery). Ogólna wersja przez compute shader i `glMultiDrawElementsIndirect` (GL 4.3). | `renderers/TemporalTerrainRasterizer`, `renderers/SectionRasterizer` | Duży projekt, który zmienia ścieżkę rysowania terenu. Największy możliwy zysk w gęstych bazach i miastach. |

Sprawdzone i niepotrzebne: strumieniowe wysyłanie danych przez trwale zmapowany bufor z fence'ami (`UploadingBufferStream`) Embeddium już ma (`MappedStagingBuffer`). Kompaktowy format wierzchołków (`NvidiumCompactChunkVertex`) też ma już własny.

### Odłożone na później: shadery

Na razie nie robimy nic, co dotyczy paczek shaderów. Wrócimy do tego później.

| Trudność | Propozycja | Uwagi |
|---|---|---|
| Trudna | Port Oculusa 1.19.2 na wewnętrzne API Embeddium (Sodium 0.5), wzorowany na wsparciu Embeddium w Oculusie 1.6.15+ dla 1.20.1. | Oculus jest na LGPL-3.0. Bez tego Valhelsia z Embeddium nie ma shaderów. |
| Łatwa | Włączyć z powrotem zakładkę „Shader Packs...” (`ENABLE_SHADER_PACK_BUTTON = true`), gdy będzie zgodny Oculus. | Zależy od punktu wyżej. |
| Średnia | Dopasować zakres wersji Oculusa w `mods.toml` (dziś `(1.6.15,)`) do sportowanego Oculusa. | Zależy od portu. |
| Średnia | Dodać Oculusa i paczkę shaderów z Valhelsii (Complementary) do testu `compat-test`. | Zależy od portu. |
| Łatwa | Sprawdzić optymalizację render passów z aktywnymi shaderami (dziś jest wtedy wyłączona przez `ShaderModBridge`). | Zależy od portu. |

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
