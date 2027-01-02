# Pierin-oh! Script 2.0 (`.piho`) — Documentazione e Riferimento

**Pierin-oh! Script 2.0** è il linguaggio di scripting progettato specificamente per programmare il braccio robotico 6-DOF **Pierin-oh!**. Combina una sintassi moderna e leggibile con primitive di cinematica diretta/inversa, rilevamento collisioni preventivo, subroutine e gestione reattiva dei sensori.

---

## Indice

1. [Architettura e ciclo di esecuzione](#1-architettura-e-ciclo-di-esecuzione)
2. [Regole lessicali e commenti](#2-regole-lessicali-e-commenti)
3. [Variabili, costanti e tipi di dati](#3-variabili-costanti-e-tipi-di-dati)
4. [Operatori e precedenza](#4-operatori-e-precedenza)
5. [Controllo di flusso](#5-controllo-di-flusso)
6. [Subroutine (`fn` e `return`)](#6-subroutine-fn-e-return)
7. [API Robotica (`arm.*`) e sistema di coordinate](#7-api-robotica-arm-e-sistema-di-coordinate)
8. [API Sensori (`sensor.*`), `wait_until` e `watch`](#8-api-sensori-sensor-wait_until-e-watch)
9. [Funzioni built-in (matematica, utilità, temporizzazione)](#9-funzioni-built-in-matematica-utilità-temporizzazione)
10. [Telemetria seriale da Arduino (`SENSOR`)](#10-telemetria-seriale-da-arduino-sensor)
11. [Limiti di sicurezza, verifica preventiva ed E-STOP](#11-limiti-di-sicurezza-verifica-preventiva-ed-e-stop)
12. [Esecuzione da GUI e da CLI](#12-esecuzione-da-gui-e-da-cli)
13. [Esempi pratici completi](#13-esempi-pratici-completi)

---

## 1. Architettura e ciclo di esecuzione

Ogni script `.piho` viene analizzato e validato **prima** di muovere i servomotori reali:

```mermaid
flowchart LR
    A["Codice .piho"] --> B["Lexer + Parser"]
    B --> C["Dry-Run su VirtualArmDriver"]
    C -->|"Collisione / IK / Errore"| D["Blocco con numero di riga"]
    C -->|"OK"| E["Esecuzione su Braccio Reale o Simulatore"]
    F["SensorRegistry (Seriale + Webcam)"] --> E
```

- **Dry-Run (`Verify` / pre-controllo automatico):** esegue lo script su un driver virtuale con copia isolata dei sensori (`SensorRegistry.snapshot()`), verificando sintassi, intervalli degli angoli, cinematica inversa e traiettorie anti-collisione su ogni passo.
- **Stop immediato:** in qualunque momento il pulsante **E-STOP** o il tasto `Esc` interrompe cicli, `wait`, `wait_until` e invia `STOP` ad Arduino.

---

## 2. Regole lessicali e commenti

- **Separatori di istruzione:** andare a capo (`\n`) termina automaticamente l'istruzione; il punto e virgola (`;`) è facoltativo (utile per mettere più istruzioni sulla stessa riga o nel ciclo `for` stile C).
- **Case-sensitivity:** identificatori, parole chiave e nomi di funzione sono **case-sensitive** (`arm.home()` ≠ `arm.Home()`). I **nomi dei sensori** in `SensorRegistry` sono invece **case-insensitive** (`"Object_Distance"` ≡ `"object_distance"`).
- **Commenti supportati:**
  ```js
  // Commento su singola riga
  # Commento su singola riga (stile shell/Python)
  /* Commento
     su più righe */
  ```
- **Parole chiave riservate:**
  `let`, `const`, `fn`, `return`, `if`, `else`, `while`, `for`, `in`, `repeat`, `break`, `continue`, `watch`, `when`, `unwatch`, `true`, `false`, `null`, `and`, `or`, `not`.

---

## 3. Variabili, costanti e tipi di dati

### Dichiarazione
```js
let angolo = 30          // variabile mutabile (scope di blocco)
const SAFE_Z = 0.28      // costante immutabile (riassegnarla genera errore)
angolo = 45              // OK
angolo += 10             // ora vale 55
```

### Costanti globali predefinite

| Costante | Valore | Descrizione |
| :--- | :--- | :--- |
| `PI` | `3.141592653589793` | Pi greco |
| `HOME` | `pose(0, 0, 0, 0, 0, 55)` | Posa verticale di home |
| `PARK` | `pose(0, 60, 60, 0, -60, 20)` | Posa ripiegata di parcheggio |

### Tipi di valore di prima classe

| Tipo | Creazione / Letterale | Proprietà / Operazioni | Truthiness (`if`) |
| :--- | :--- | :--- | :--- |
| **Number** | `42`, `-12.5`, `0.28` (virgola mobile `double`) | Aritmetica, confronti | `false` se `0`, `true` altrimenti |
| **Boolean** | `true`, `false` | Logica (`and`/`&&`, `or`/`\|\|`, `not`/`!`) | `true` / `false` |
| **String** | `"Ciao\nMondo"` (escape: `\n`, `\t`, `\"`, `\\`) | `.length`, `len(s)`, concatenazione con `+` | `false` se vuota `""` |
| **Vec3** | `vec3(x, y, z)` (metri) | `.x`, `.y`, `.z`, `v1 + v2`, `v1 - v2`, `v * k`, `k * v`, `-v` | sempre `true` |
| **Pose** | `pose(sh, sv, ev, wr, wv, cs)` (gradi) | `.sh`, `.sv`, `.ev`, `.wr`, `.wv`, `.cs` | sempre `true` |
| **List** | `[10, 20, 30]` (virgola finale ammessa; immutabile) | `lista[i]`, `.length`, `.size`, `len(lista)`, `for..in` | `false` se vuota `[]` |
| **Null** | `null` | Valore di ritorno di funzioni senza `return` | `false` |

> [!TIP]
> Le operazioni su `vec3` rendono facilissimo calcolare offset 3D in modo pulito:
> ```js
> let offset_alto = vec3(0, 0, 0.04)
> let bersaglio   = vec3(0.0, 0.27, 0.24)
> let approccio   = bersaglio + offset_alto   // vec3(0.000, 0.270, 0.280)
> ```

---

## 4. Operatori e precedenza

Dalla precedenza **più alta** alla **più bassa**:

1. **Accesso / chiamata:** `obj.prop`, `fn(...)`, `lista[i]`
2. **Unari:** `-x` (negazione numerica o di `vec3`), `!x` / `not x`
3. **Moltiplicativi:** `*`, `/`, `%` (divisione/modulo per zero generano errore)
4. **Additivi:** `+`, `-` (`+` concatena se almeno un operando è stringa; `+`/`-` operano anche tra `vec3`)
5. **Confronto:** `<`, `<=`, `>`, `>=`
6. **Uguaglianza:** `==`, `!=` (per i numeri confronta con tolleranza `1e-9`)
7. **AND logico (short-circuit):** `&&` oppure `and`
8. **OR logico (short-circuit):** `||` oppure `or`
9. **Assegnazione (solo istruzione):** `=`, `+=`, `-=`, `*=`, `/=`

---

## 5. Controllo di flusso

Le parentesi attorno alle condizioni in `if`, `while`, `repeat` e `when` sono **opzionali** (entrambe le forme `if (x > 0) { ... }` e `if x > 0 { ... }` sono valide). Le parentesi graffe `{ ... }` per il corpo sono sempre obbligatorie.

### Condizionale `if / else if / else`
```js
let dist = sensor.read("object_distance", 1.0)
if (dist < 0.08) {
    print("Oggetto vicinissimo")
} else if (dist < 0.20) {
    print("Oggetto rilevato")
} else {
    print("Nessun oggetto")
}
```

### Ciclo `while`
```js
let tentativi = 0
while (tentativi < 3 and !sensor.exists("object_distance")) {
    wait(200)
    tentativi += 1
}
```

### Ciclo `for` (stile C)
```js
for (let i = 0; i < 4; i += 1) {
    arm.sh(-30 + i * 20)
}
```

### Ciclo `for .. in` (su liste o `range`)
```js
let angoli = [-30, 0, 30]
for (let a in angoli) {
    arm.sh(a)
}

// Forma compatta senza parentesi e senza `let`, con range()
for x in range(-0.04, 0.05, 0.02) {
    arm.goto(vec3(x, 0.27, 0.28), 90)
}
```

### Ciclo `repeat`
```js
repeat (3) {
    arm.open()
    wait(150)
    arm.close()
    wait(150)
}
```

### `break` e `continue`
Funzionano in `while`, `for`, `for..in` e `repeat` per uscire dal ciclo o saltare all'iterazione successiva.

---

## 6. Subroutine (`fn` e `return`)

Le funzioni definite a livello globale vengono **registrate prima dell'esecuzione** (*hoisting*), quindi possono essere chiamate anche prima del punto in cui sono dichiarate.

```js
fn sposta_z(punto, nuovo_z) {
    return vec3(punto.x, punto.y, nuovo_z)
}

fn prendi(bersaglio, chiusura) {
    let sopra = sposta_z(bersaglio, 0.28)
    arm.goto(sopra, 90)
    arm.open()
    arm.goto(bersaglio, 90)
    arm.clamp(chiusura)
    wait(250)
    arm.goto(sopra, 90)
    return true
}
```

- **Scope:** i parametri e le variabili dichiarate dentro `fn` sono locali; le funzioni hanno accesso alle variabili/costanti globali.
- **Ritorno:** `return` senza espressione (o fine della funzione) restituisce `null`.
- **Sicurezza ricorsione:** profondità massima dello stack di chiamata = **`64`**.

---

## 7. API Robotica (`arm.*`) e sistema di coordinate

### Sistema di coordinate 3D (metri) e `pitch` (gradi)

- **`+Z`**: verticale verso l'alto dal piano di appoggio.
- **`+Y`**: in avanti davanti al braccio quando `SH = 0°`.
- **`+X`**: verso destra quando `SH = +90°`.
- **`pitch`** (`SV + EV + WV`): inclinazione della pinza rispetto alla verticale `+Z`:
  - `0°` = pinza puntata dritta verso l'alto
  - `90°` = pinza orizzontale in avanti
  - `180°` = pinza puntata dritta verso il basso

> [!NOTE]
> Con le dimensioni di default di Pierin-oh! (`H0 = 0,135 m`, `L1 = 0,105 m`, `L2 = 0,100 m`, `L3 = 0,155 m`) e limiti servo `[-90°, +90°]`, la zona di lavoro cartesiana più comoda con pinza orizzontale (`pitch = 90°`) è circa `x ∈ [-0.08, +0.08] m`, `y ∈ [0.25, 0.28] m`, `z ∈ [0.23, 0.29] m`.

### Metodi disponibili su `arm`

| Metodo | Argomenti / Range | Ritorno | Descrizione |
| :--- | :--- | :--- | :--- |
| `arm.home()` | — | `true` | Porta il braccio nella posa `HOME` `(0,0,0,0,0,55)` |
| `arm.park()` | — | `true` | Porta il braccio nella posa ripiegata `PARK` `(0,60,60,0,-60,20)` |
| `arm.relax()` | — | `null` | Salva la posa su EEPROM e spegne la coppia PWM su tutti i servo |
| `arm.stop()` | — | `null` | Arresto immediato di emergenza (`STOP`) |
| `arm.speed(s)` | `s ∈ [1, 100]` | `null` | Imposta la velocità di interpolazione su Arduino |
| `arm.sh(deg)` | `deg ∈ [-90, 90]` | `true` | Ruota la spalla in orizzontale (base) |
| `arm.sv(deg)` | `deg ∈ [-90, 90]` | `true` | Muove la spalla in verticale (con controllo collisioni) |
| `arm.ev(deg)` | `deg ∈ [-90, 90]` | `true` | Muove il gomito in verticale (con controllo collisioni) |
| `arm.wr(deg)` | `deg ∈ [-90, 90]` | `true` | Ruota il polso (roll) |
| `arm.wv(deg)` | `deg ∈ [-90, 90]` | `true` | Inclina il polso in verticale (con controllo collisioni) |
| `arm.open()` | — | `true` | Apre completamente la pinza (`20°`) |
| `arm.close()` | — | `true` | Chiude completamente la pinza (`90°`) |
| `arm.clamp(deg)` | `deg ∈ [20, 90]` | `true` | Imposta l'apertura/chiusura precisa della pinza |
| `arm.move(p)` | `pose` | `true` | Movimento coordinato simultaneo dei 6 assi (`MOVE`) verso una `pose` |
| `arm.move(sh, sv, ev, wr, wv, cs)` | 5× `[-90, 90]`, `cs ∈ [20, 90]` | `true` | Movimento coordinato simultaneo dei 6 assi |
| `arm.goto(v, pitch)` | `vec3`, `pitch` (gradi) | `true` | Cinematica inversa 3D verso `vec3(x,y,z)` con verifica collisioni |
| `arm.goto(x, y, z, pitch)` | metri, gradi | `true` | Forma esplicita della cinematica inversa 3D |
| `arm.pose()` | — | `Pose` | Restituisce la posa attuale (`.sh`, `.sv`, `.ev`, `.wr`, `.wv`, `.cs`) |
| `arm.position()` | — | `Vec3` | Restituisce la posizione 3D `(x, y, z)` della punta (cinematica diretta) |

---

## 8. API Sensori (`sensor.*`), `wait_until` e `watch`

### Metodi `sensor.*`

| Metodo | Argomenti | Ritorno | Descrizione |
| :--- | :--- | :--- | :--- |
| `sensor.read(nome)` | `string` | `Number` | Legge il valore del sensore (`0.0` se assente) |
| `sensor.read(nome, default)` | `string`, `Number` | `Number` | Legge il valore del sensore o `default` se assente |
| `sensor.exists(nome)` | `string` | `Boolean` | `true` se il sensore ha un valore o un provider registrato |
| `sensor.set(nome, valore)` | `string`, `Number` | `null` | Imposta un valore (ideale per simulazioni e test) |

### Sensori integrati già disponibili (host)

| Nome sensore | Valori | Origine |
| :--- | :--- | :--- |
| `connected` | `1` (connesso) / `0` (disconnesso) | Stato porta seriale |
| `face_detected` | `1` (volto presente) / `0` | Telecamera / OpenCV |
| `face_x` | Coordinata X del volto rilevato | Telecamera / OpenCV |
| `face_y` | Coordinata Y del volto rilevato | Telecamera / OpenCV |

### Attesa condizionata: `wait_until(condizione, timeoutMs)`

Valuta ripetutamente `condizione` (ogni 20 ms) fino a quando diventa vera oppure scade `timeoutMs` (`0..300000` ms). Restituisce `true` se la condizione si è verificata, `false` in caso di timeout.

```js
if (wait_until(sensor.read("object_distance", 99) < 0.10, 5000)) {
    print("Oggetto pronto!")
} else {
    print("Timeout: nessun oggetto rilevato")
}
```

> [!NOTE]
> In modalità verifica (`Verify` / dry-run), `wait_until` **non blocca mai**: se la condizione è già vera restituisce `true`, altrimenti restituisce subito `false`.

### Guardie reattive: `watch ... when` e `unwatch`

Permettono di registrare reazioni automatiche (es. sicurezza su sovraccarico o finecorsa) valutate prima di ogni comando `arm.*` e durante `wait` / `wait_until`:

```js
watch "sovraccarico" when (sensor.read("clamp_force", 0) > 8.0) {
    print("Sovraccarico pinza! Apro e fermo.")
    arm.open()
    arm.stop()
}

// ... operazioni di presa e movimentazione ...

unwatch "sovraccarico"
```

- Un watcher non si auto-innesca ricorsivamente mentre il suo blocco è già in esecuzione.
- Ridefinire `watch` con lo stesso nome sostituisce il watcher precedente; `unwatch "nome"` lo rimuove.

---

## 9. Funzioni built-in (matematica, utilità, temporizzazione)

| Funzione | Firma | Note |
| :--- | :--- | :--- |
| `vec3` | `vec3(x, y, z)` | Costruisce un vettore 3D (in metri) |
| `pose` | `pose(sh, sv, ev, wr, wv, cs)` | Costruisce una posa 6-assi validata nei limiti |
| `wait` | `wait(ms)` | Pausa interrompibile da E-STOP (`0..300000` ms); istantanea in dry-run |
| `wait_until` | `wait_until(condExpr, timeoutMs)` | Attesa condizionata lazy (`0..300000` ms) |
| `print` | `print(a, b, ...)` | Scrive nel pannello Feedback (o stdout in CLI) |
| `abs` | `abs(x)` | Valore assoluto |
| `min` / `max` | `min(a, b)`, `max(a, b)` | Minimo / massimo tra due numeri |
| `clamp` | `clamp(v, lo, hi)` | Limita `v` nell'intervallo `[lo, hi]` |
| `sin` / `cos` / `tan` | `sin(deg)`, `cos(deg)`, `tan(deg)` | Trigonometria con angolo **in gradi** |
| `sqrt` | `sqrt(x)` | Radice quadrata (`x >= 0`) |
| `hypot` | `hypot(a, b)` | $\sqrt{a^2 + b^2}$ |
| `round` / `floor` / `ceil` | `round(x)`, `floor(x)`, `ceil(x)` | Arrotondamenti |
| `len` | `len(listaOStringa)` | Numero di elementi di una lista o lunghezza stringa |
| `range` | `range(start, end [, step])` | Genera una lista numerica (esclude `end`; max `10000` elementi) |

---

## 10. Telemetria seriale da Arduino (`SENSOR`)

Qualsiasi sensore collegato ad Arduino Nano (es. distanza laser **VL53L0X** su I2C, sensore di forza **FSR402** su `A0`, microswitch di finecorsa) può inviare letture a Pierin-oh! semplicemente stampando una riga sulla seriale (`115200` baud) nel formato:

```text
SENSOR <nome>=<valore>\n
```

Esempi lato sketch Arduino:
```cpp
Serial.print("SENSOR object_distance=");
Serial.println(distanceMeters, 3);

Serial.print("SENSOR clamp_force=");
Serial.println(forceNewtons, 2);

Serial.println("SENSOR limit_switch=true");   // true -> 1.0, false -> 0.0
```

Il `Dispatcher` di Pierin-oh! intercetta automaticamente queste righe senza interferire con i messaggi `ACK [<ID>]`, e le rende immediatamente disponibili agli script `.piho` tramite `sensor.read(...)`, `wait_until(...)` e `watch ... when (...)`.

---

## 11. Limiti di sicurezza, verifica preventiva ed E-STOP

| Protezione | Valore / Comportamento |
| :--- | :--- |
| **Anti-loop infinito** | Massimo **`50.000`** passi per esecuzione (`DEFAULT_MAX_STEPS`) |
| **Anti-ricorsione infinita** | Profondità massima di chiamata **`64`** (`DEFAULT_MAX_CALL_DEPTH`) |
| **Limiti giunti** | `SH`, `SV`, `EV`, `WR`, `WV ∈ [-90°, +90°]`; pinza `CS ∈ [20°, 90°]` |
| **Anti-collisione** | Sweep dell'intera traiettoria ogni `5°` contro piano (`floorMargin`), colonna base (`baseRadius`) e auto-collisione |
| **Range massimo `wait` / `wait_until`** | `0 .. 300.000` ms (5 minuti) |
| **Range massimo `range()`** | `10.000` elementi |
| **E-STOP** | Pulsante rosso **E-STOP** o tasto `Esc` interrompe lo script e manda `STOP` immediato ad Arduino |

---

## 12. Esecuzione da GUI e da CLI

### Dalla GUI (tab *Program*)
- **Verify:** esegue la verifica completa (sintassi + IK + collisioni) senza muovere il braccio fisico.
- **Run / Stop:** esegue o arresta lo script (in **Simulation Mode** muove solo il Digital Twin 2D).
- **Record Pose (*Teach & Repeat*):** inserisce nell'editor la posa attuale del braccio come `arm.move(sh, sv, ev, wr, wv, cs)`.
- **Scorciatoie tastiera:** `Ctrl+O` (apri), `Ctrl+S` (salva), `Ctrl+R` (esegui), `Ctrl+Z` / `Ctrl+Y` (annulla / ripeti), `Esc` (E-STOP).

### Da riga di comando (CLI)
```bash
# Verifica statica + dry-run anti-collisione
java -jar target/Pierin-oh-1.1.0-SNAPSHOT-jar-with-dependencies.jar \
  --verify "src/main/piho/Sensor Pick And Place.piho"

# Esecuzione in simulazione (senza Arduino)
java -jar target/Pierin-oh-1.1.0-SNAPSHOT-jar-with-dependencies.jar \
  --simulate --run "src/main/piho/Sensor Pick And Place.piho"

# Esecuzione su braccio reale via seriale
java -jar target/Pierin-oh-1.1.0-SNAPSHOT-jar-with-dependencies.jar \
  --port /dev/ttyUSB0 --baud 115200 --run "src/main/piho/My Yakult.piho"
```

---

## 13. Esempi pratici completi

### A. Pick & Place parametrico con subroutine, liste e sensori
```js
const SAFE_Z = 0.28
const PICK_Z = 0.24
const PITCH  = 90

fn pick_object(target, grip) {
    let above = vec3(target.x, target.y, SAFE_Z)
    arm.goto(above, PITCH)
    arm.open()
    arm.goto(target, PITCH)
    arm.clamp(grip)
    wait(250)
    arm.goto(above, PITCH)
    return true
}

fn place_object(target) {
    let above = vec3(target.x, target.y, SAFE_Z)
    arm.goto(above, PITCH)
    arm.goto(target, PITCH)
    arm.open()
    wait(200)
    arm.goto(above, PITCH)
}

watch "overload" when (sensor.read("clamp_force", 0) > 8.0) {
    print("Sovraccarico rilevato! Apertura pinza.")
    arm.open()
    arm.stop()
}

arm.speed(75)
arm.home()

let punti = [
    vec3(-0.05, 0.27, PICK_Z),
    vec3( 0.00, 0.27, PICK_Z),
    vec3( 0.05, 0.27, PICK_Z)
]

for (let i = 0; i < len(punti); i += 1) {
    let src = punti[i]
    let dst = src + vec3(0.03, 0, 0)

    if (sensor.exists("object_distance")) {
        if (!wait_until(sensor.read("object_distance") < 0.12, 5000)) {
            print("Timeout sensore al ciclo", i)
            continue
        }
    }

    pick_object(src, 70)
    place_object(dst)
}

unwatch "overload"
arm.park()
arm.relax()
```

### B. Scansione con telecamera (*visual tracking* semplificato)
```js
arm.speed(50)
arm.home()

// Attende fino a 10 secondi che OpenCV rilevi un volto
if (wait_until(sensor.read("face_detected", 0) == 1, 10000)) {
    let fx = sensor.read("face_x", 0)
    print("Volto rilevato a X =", fx)
    let target_sh = clamp(round(fx * 0.1), -60, 60)
    arm.sh(target_sh)
    wait(500)
} else {
    print("Nessun volto rilevato.")
}

arm.park()
arm.relax()
```
