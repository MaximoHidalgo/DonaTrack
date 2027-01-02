# Flujo de Trabajo Git con Dos Remotos (`origin` y `personal`)

Guía operativa para trabajar en **DonaTrack** manteniendo aislado tu repositorio personal (`MaximoHidalgo/DonaTrack`) del repositorio compartido del TP (`matefernandezcc/DonaTrack`), sincronizando entre dos computadoras y trayendo cambios de tu compañero de forma controlada.

---

## 1. Arquitectura de Remotos y Ramas

### Remotos configurados

| Remoto | URL | Propósito |
| :--- | :--- | :--- |
| `origin` | `https://github.com/matefernandezcc/DonaTrack.git` | Repositorio compartido del TP (lectura/revisión de cambios de tu compañero). |
| `personal` | `https://github.com/MaximoHidalgo/DonaTrack.git` | Repositorio personal (donde subís tu trabajo diario desde tus 2 PCs). |

### Mapa de ramas locales

| Rama local | Upstream (tracking) | Rol |
| :--- | :--- | :--- |
| `personal` | `personal/main` | Tu rama principal de trabajo diario. Todo `git push` desde aquí sube a `MaximoHidalgo/DonaTrack`. |
| `main` | `origin/main` | Espejo limpio de la rama `main` del TP compartido. |
| `dev` | `origin/dev` | Espejo limpio de la rama `dev` del TP compartido. |

### Decisiones de configuración (trade-offs)

1. **Rama local `personal` apuntando a `personal/main`:** evita confusiones visuales en VS Code y en consola entre tu `main` personal y el `main` del TP. El trade-off es que la rama local (`personal`) y la remota (`main`) tienen nombres distintos, por lo que Git en su modo por defecto (`push.default = simple`) rechazaría un `git push` sin argumentos.
2. **`git config push.default upstream`:** resuelve el trade-off anterior haciendo que `git push` sin argumentos suba siempre a la rama upstream configurada (`personal/main` cuando estás en `personal`).
3. **`git config fetch.prune true`:** cada `git fetch` elimina automáticamente las referencias remotas locales de ramas que ya fueron borradas en GitHub, evitando ramas "fantasma" en el selector de VS Code.

---

## 2. ¿Por qué aparece `personal/HEAD` en VS Code?

En la lista de **remote branches** de VS Code pueden verse dos entradas bajo `personal/`:
- `personal/HEAD`
- `personal/main`

**No son dos ramas.** `personal/HEAD` es una **referencia simbólica** (un alias interno de Git que apunta a `personal/main`) que indica cuál es la rama por defecto del remoto `personal`.

Si te molesta verla duplicada en el selector de ramas de VS Code, podés eliminar esa referencia simbólica local sin afectar ninguna rama ni tu repositorio en GitHub:

```powershell
git remote set-head personal -d
```

---

## 3. Sincronizar tu repositorio personal (entre tus 2 PCs)

Siempre trabajá posicionado en `personal` (o en sub-ramas con prefijo `personal/...`).

```powershell
# Verificar en qué rama estás
git branch -vv

# Descargar novedades de tu repo personal sin aplicarlas todavía
git fetch personal

# Traer e integrar los commits que subiste desde tu otra computadora
git pull
# Equivalente explícito:
# git pull personal main

# Subir tus commits locales a tu repo personal (personal/main)
git push
```

### Crear una rama adicional en tu repo personal

Para distinguirla claramente de las ramas del TP, usá el prefijo `personal/`:

```powershell
# Crear y cambiarte a la nueva rama
git switch -c personal/nombre-feature

# Primer push (configura el tracking hacia el remoto personal)
git push -u personal personal/nombre-feature
```

---

## 4. Revisar cambios del TP compartido (`origin`) antes de traerlos

`git fetch origin` solo descarga los metadatos y commits del TP en las referencias `origin/*`; **no modifica tu rama `personal` ni tu directorio de trabajo**.

```powershell
# 1. Descargar lo último del repo del TP
git fetch origin

# 2. Ver qué commits nuevos tiene el TP que todavía no están en tu rama personal
git log personal..origin/main --oneline

# 3. Ver un resumen de qué archivos cambiaron respecto a tu rama personal
git diff personal..origin/main --stat

# 4. Inspeccionar el detalle línea por línea de un archivo puntual
git diff personal..origin/main -- ruta/al/archivo
```

> Si tu compañero trabaja sobre `dev` en lugar de `main`, reemplazá `origin/main` por `origin/dev` en los comandos anteriores.

---

## 5. Actualizar tus ramas espejo del TP (`main` y `dev`)

Si querés mantener tus ramas locales `main` y `dev` sincronizadas con el TP compartido para inspeccionarlas localmente:

```powershell
# Actualizar main local con origin/main
git switch main
git pull origin main

# Actualizar dev local con origin/dev
git switch dev
git pull origin dev

# Volver a tu rama de trabajo personal
git switch personal
```

---

## 6. Traer los cambios del TP a tu rama `personal`

Una vez que revisaste con `git log` / `git diff` que los cambios de tu compañero están bien y querés incorporarlos a tu rama personal:

```powershell
# 1. Asegurate de estar en tu rama personal con el working tree limpio
git switch personal
git status

# 2. Traer lo último del TP (por si hubo cambios recientes)
git fetch origin

# 3. Mezclar los cambios del TP en tu rama personal
git merge origin/main

# 4. Subir el resultado actualizado a tu repo personal
git push
```

### Si aparecen conflictos durante el merge

1. Git listará los archivos en conflicto (`git status`).
2. Resolvé los conflictos manualmente en VS Code.
3. Marcá los archivos como resueltos y cerrá el merge:

```powershell
git add .
git commit
git push
```

Si en medio de un conflicto decidís cancelar la operación y dejar `personal` como estaba antes:

```powershell
git merge --abort
```

---

## 7. Configurar tu segunda computadora igual que esta

En la otra PC, con el working tree limpio (`git status` sin cambios pendientes) y ambos remotos (`origin` y `personal`) ya agregados:

```powershell
# 1. Traer todas las referencias y limpiar ramas remotas borradas
git fetch --all --prune

# 2. Crear la rama local personal apuntando a personal/main
git switch -c personal --track personal/main

# 3. Dejar main local alineada con origin/main
git branch -f main origin/main

# 4. Aplicar las mismas configuraciones de push y prune en el repo local
git config push.default upstream
git config fetch.prune true
```

### Extra de seguridad (opcional): bloquear `git push` hacia el TP compartido

Si querés evitar cualquier push accidental hacia `origin` manteniendo activos `git fetch origin` y `git pull origin`:

```powershell
git remote set-url --push origin DISABLED
```

Si algún día necesitás volver a habilitar push hacia `origin`:

```powershell
git remote set-url --push origin https://github.com/matefernandezcc/DonaTrack.git
```

---

# Referencias

- [Git Reference: `git-remote`](https://git-scm.com/docs/git-remote) — Administración de repositorios remotos, `set-head` y `set-url --push`.
- [Git Reference: `git-fetch`](https://git-scm.com/docs/git-fetch) — Descarga de objetos y referencias remotas y opción `--prune`.
- [Git Reference: `git-pull`](https://git-scm.com/docs/git-pull) — Integración de cambios desde un repositorio remoto.
- [Git Reference: `git-branch`](https://git-scm.com/docs/git-branch) — Gestión de ramas locales, tracking (`--track`, `--set-upstream-to`) y recolocación (`-f`).
- [Git Reference: `git-merge`](https://git-scm.com/docs/git-merge) — Fusión de historiales y cancelación segura (`--abort`).
- [Git Reference: `git-config`](https://git-scm.com/docs/git-config) — Configuración de `push.default` y `fetch.prune`.
