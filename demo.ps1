<#
.SYNOPSIS
  Punto de entrada de la demo grupal HigiePro (Windows PowerShell 5.1 o PowerShell 7).
  Ejecutar desde la carpeta "PROYECTO FINAL\codigo". Todas las acciones afectan SOLO al proyecto Docker "higiepro".

.EXAMPLE
  .\demo.ps1 normal                     # NORMAL: construye, arranca, verifica salud y ejecuta un pedido completo
  .\demo.ps1 concurrencia               # CONCURRENCIA: carrera por 5 unidades (barrera común) + variante con línea sin stock
  .\demo.ps1 carga -Vus 20 -Duracion 60s  # CARGA: k6 con la semilla reproducible
  .\demo.ps1 ha                         # ALTA DISPONIBILIDAD: dos réplicas del backend detrás de Nginx
  .\demo.ps1 degradado -Proveedor mensajeria -Modo caido   # PROVEEDOR DEGRADADO (normal | lento | caido)
  .\demo.ps1 degradado -Adaptador MENSAJERIA_B             # sustituye el proveedor de mensajería por configuración
  .\demo.ps1 escenario seguridad        # cualquier escenario del laboratorio
  .\demo.ps1 escenario resiliencia -Proveedor inventario -Modo caido     # proveedor: mensajeria | inventario | facturacion
  .\demo.ps1 escenario alta-disponibilidad -Falla falla-proceso           # falla: matar | detener | falla-proceso; -Rolling = despliegue escalonado
  .\demo.ps1 estado | parar | recuperar | nueva-ejecucion | limpiar -Confirmar
#>
[CmdletBinding()]
param(
    [Parameter(Position = 0)]
    [ValidateSet('normal', 'ha', 'concurrencia', 'carga', 'degradado', 'escenario', 'estado', 'parar', 'recuperar', 'nueva-ejecucion',
        'limpiar', 'semilla-carga', 'certificado', 'pruebas-ui', 'matriz', 'prueba-rapida', 'ayuda')]
    [string]$Accion = 'ayuda',
    [Parameter(Position = 1)][string]$Nombre,
    [string]$Proveedor = 'mensajeria',
    [ValidateSet('normal', 'lento', 'caido')][string]$Modo = 'caido',
    [string]$Adaptador,
    [int]$Vus = 20,
    [string]$Duracion = '60s',
    [string]$Parametros = '{}',
    [ValidateSet('matar', 'detener', 'falla-proceso')][string]$Falla = 'matar',
    [switch]$Rolling,
    [switch]$SinConstruir,
    [switch]$Confirmar
)

$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
$Url = 'https://localhost'
$Proyecto = @('compose', '-p', 'higiepro', '--profile', 'lab')
$UpstreamNormal = 'server 172.28.0.10:8080 max_fails=1 fail_timeout=10s;'
$UpstreamHa = 'server 172.28.0.10:8080 max_fails=1 fail_timeout=10s; server 172.28.0.11:8080 max_fails=1 fail_timeout=10s;'
$Secreto = ((Get-Content .env | Where-Object { $_ -match '^PRUEBAS_CLIENT_SECRET=' }) -replace '^PRUEBAS_CLIENT_SECRET=', '').Trim()

function Write-Paso([string]$Texto) { Write-Host "`n==> $Texto" -ForegroundColor Cyan }
function Write-Ok([string]$Texto) { Write-Host "    [OK] $Texto" -ForegroundColor Green }
function Write-Aviso([string]$Texto) { Write-Host "    [!] $Texto" -ForegroundColor Yellow }

# Funciones SIMPLES (sin bloque param): así "-p", "-d" y demás opciones de docker llegan intactas en $args
# (en una función avanzada PowerShell las tomaría como -PipelineVariable o -Debug).
# Docker escribe su progreso en stderr; en Windows PowerShell 5.1 eso se volvería un error terminante con
# $ErrorActionPreference = 'Stop', por eso aquí se usa 'Continue' y el éxito se decide SOLO por el código de salida.
function Invoke-Docker {
    $previo = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & docker @args 2>&1 | ForEach-Object {
            $linea = if ($_ -is [System.Management.Automation.ErrorRecord]) { $_.Exception.Message } else { "$_" }
            if ($linea.Trim()) { Write-Host "    $linea" -ForegroundColor DarkGray }
        }
        $codigo = $LASTEXITCODE
    } finally { $ErrorActionPreference = $previo }
    if ($codigo -ne 0) { throw "docker $($args -join ' ') terminó con código $codigo" }
}

# Consulta silenciosa (p. ej. docker inspect de un contenedor que quizá no existe): devuelve stdout o $null, nunca lanza.
function Get-Docker {
    $previo = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try { $salida = & docker @args 2>$null } finally { $ErrorActionPreference = $previo }
    if ($LASTEXITCODE -ne 0) { return $null }
    return $salida
}

function Get-SaludContenedor([string]$Contenedor) { Get-Docker inspect --format '{{.State.Health.Status}}' $Contenedor }
function Get-EstadoContenedor([string]$Contenedor) { Get-Docker inspect --format '{{.State.Status}}' $Contenedor }

# Certificado local autofirmado: este script lo acepta solo para sus propias llamadas a https://localhost.
if ($PSVersionTable.PSVersion.Major -lt 6) {
    if (-not ([System.Management.Automation.PSTypeName]'HigieProConfiarLocal').Type) {
        Add-Type -TypeDefinition @'
using System.Net; using System.Security.Cryptography.X509Certificates;
public class HigieProConfiarLocal : ICertificatePolicy {
  public bool CheckValidationResult(ServicePoint s, X509Certificate c, WebRequest r, int p) { return r.RequestUri.Host == "localhost"; }
}
'@
    }
    [System.Net.ServicePointManager]::CertificatePolicy = New-Object HigieProConfiarLocal
    [System.Net.ServicePointManager]::SecurityProtocol = [System.Net.SecurityProtocolType]::Tls12
}

function Invoke-Api {
    param([string]$Metodo = 'GET', [string]$Ruta, $Cuerpo = $null, [string]$Token, [int]$Timeout = 120, [hashtable]$Cabeceras = @{})
    $h = @{}
    foreach ($k in $Cabeceras.Keys) { $h[$k] = $Cabeceras[$k] }
    if ($Token) { $h['Authorization'] = "Bearer $Token" }
    $p = @{ Method = $Metodo; Uri = "$Url$Ruta"; Headers = $h; TimeoutSec = $Timeout; ContentType = 'application/json; charset=utf-8'; UseBasicParsing = $true }
    if ($null -ne $Cuerpo) { $p['Body'] = [System.Text.Encoding]::UTF8.GetBytes(($Cuerpo | ConvertTo-Json -Depth 12 -Compress)) }
    if ($PSVersionTable.PSVersion.Major -ge 6) { $p['SkipCertificateCheck'] = $true }
    try {
        $r = Invoke-WebRequest @p
    } catch {
        $detalle = $_.ErrorDetails.Message
        $resp = $_.Exception.Response
        if (-not $detalle -and $resp -and ($resp -is [System.Net.HttpWebResponse])) {
            try { $detalle = (New-Object System.IO.StreamReader($resp.GetResponseStream(), [System.Text.Encoding]::UTF8)).ReadToEnd() } catch { }
        }
        $codigo = if ($resp) { [int]$resp.StatusCode } else { 0 }
        throw "HTTP $codigo en $Metodo $Ruta :: $detalle $(if (-not $detalle) { $_.Exception.Message })"
    }
    $texto = [System.Text.Encoding]::UTF8.GetString($r.RawContentStream.ToArray())
    if ([string]::IsNullOrWhiteSpace($texto)) { return $null }
    return ($texto | ConvertFrom-Json)
}

function Get-Token([string]$Usuario) {
    $p = @{ Method = 'POST'; Uri = "$Url/auth/realms/higiepro/protocol/openid-connect/token"; ContentType = 'application/x-www-form-urlencoded'; UseBasicParsing = $true
        Body = @{ grant_type = 'password'; client_id = 'higiepro-pruebas'; client_secret = $Secreto; username = $Usuario; password = 'Demo2026!' } }
    if ($PSVersionTable.PSVersion.Major -ge 6) { $p['SkipCertificateCheck'] = $true }
    return (Invoke-RestMethod @p).access_token
}

function Test-Url([string]$Ruta) {
    try {
        $p = @{ Uri = "$Url$Ruta"; TimeoutSec = 5; UseBasicParsing = $true }
        if ($PSVersionTable.PSVersion.Major -ge 6) { $p['SkipCertificateCheck'] = $true }
        $r = Invoke-WebRequest @p
        return ($r.StatusCode -ge 200 -and $r.StatusCode -lt 300)
    } catch { return $false }
}

function Wait-Salud([int]$TimeoutS = 600) {
    Write-Paso 'Esperando a que los servicios estén saludables'
    $controles = [ordered]@{
        'Nginx (HTTPS 443)'            = '/salud-proxy'
        'Keycloak (realm higiepro)'    = '/auth/realms/higiepro/.well-known/openid-configuration'
        'Backend (API)'                = '/api/info'
        'Tienda (catálogo público)'    = '/api/tienda/catalogo?tamano=1'
        'Simuladores locales'          = '/simuladores/api/salud'
        'Laboratorio técnico'          = '/lab/salud'
    }
    $inicio = Get-Date
    $pendientes = @($controles.Keys)
    while ($pendientes.Count -gt 0) {
        $siguen = @()
        foreach ($n in $pendientes) { if (Test-Url $controles[$n]) { Write-Ok $n } else { $siguen += $n } }
        $pendientes = $siguen
        if ($pendientes.Count -eq 0) { break }
        if (((Get-Date) - $inicio).TotalSeconds -gt $TimeoutS) { throw "Tiempo de espera agotado; siguen sin responder: $($pendientes -join ', '). Revise: docker compose -p higiepro logs" }
        Start-Sleep -Seconds 5
    }
    $w = Get-SaludContenedor 'higiepro-higiepro-worker-1'
    if ($w -eq 'healthy') { Write-Ok 'Worker (eventos y notificaciones)' } else { Write-Aviso "Worker: $w (se sigue esperando en segundo plano)" }
}

function Show-Urls {
    Write-Paso 'URLs (solo esta PC)'
    Write-Host '    Back-office ........ https://localhost/'
    Write-Host '    Tienda web ......... https://localhost/tienda/'
    Write-Host '    Keycloak (admin) ... https://localhost/auth/admin/   (admin / admin_local_2026)'
    Write-Host '    Receptores locales . https://localhost/simuladores/'
    Write-Host '    Laboratorio ........ https://localhost/laboratorio  (usuario demo.tecnico)'
    Write-Host '    Contraseña de todas las cuentas de demostración: Demo2026!'
}

function Save-Evidencia([string]$Configuracion, [string]$Escenario, $Objeto) {
    $dia = Get-Date -Format 'yyyyMMdd'
    $hora = Get-Date -Format 'HHmmss'
    $carpeta = Join-Path $PSScriptRoot "evidencias\${dia}_$Configuracion"
    New-Item -ItemType Directory -Force -Path $carpeta | Out-Null
    $ruta = Join-Path $carpeta "${hora}_$Escenario.json"
    [System.IO.File]::WriteAllText($ruta, ($Objeto | ConvertTo-Json -Depth 15), (New-Object System.Text.UTF8Encoding $false))
    return $ruta
}

function Invoke-PruebaRapida([string]$Configuracion = 'NORMAL') {
    Write-Paso 'Prueba rápida: pedido completo por los dos canales'
    $tEje = Get-Token 'ejecutivo.lima'
    $tAlm = Get-Token 'almacen.lima'
    $tCli = Get-Token 'cliente-6'
    $pasos = @()
    $p = Invoke-Api -Metodo POST -Ruta '/api/pedidos' -Token $tEje -Cuerpo @{ clienteId = 1; sede = 'LIMA'; canal = 'B2B'; observacion = 'Prueba rápida demo.ps1'; lineas = @(@{ sku = 'HIG-JAB-001'; cantidad = 2 }, @{ sku = 'HIG-PAP-012'; cantidad = 1 }) }
    $pasos += "B2B registrado $($p.codigo) (PENDIENTE) para $($p.clienteNombre)"
    $c = Invoke-Api -Metodo POST -Ruta "/api/pedidos/$($p.id)/confirmar" -Token $tEje -Cuerpo @{ version = $p.version }
    $pasos += "Confirmado: $($c.resultado) en $($c.instancia) (inventario $($c.verificacionInventario.adaptador) $($c.verificacionInventario.duracionMs) ms)"
    foreach ($e in 'EN_PREPARACION', 'DESPACHADO', 'ENTREGADO') {
        $r = Invoke-Api -Metodo POST -Ruta "/api/pedidos/$($p.id)/estado" -Token $tAlm -Cuerpo @{ estado = $e; motivo = 'Avance de almacén (prueba rápida)' }
        $pasos += "Almacén: $($r.estadoAnterior) -> $($r.pedido.estado)"
    }
    Invoke-Api -Metodo PUT -Ruta '/api/tienda/clientes/6/carrito/items/HIG-GEL-003?sede=LIMA' -Token $tCli -Cuerpo @{ cantidad = 1 } | Out-Null
    $res = Invoke-Api -Ruta '/api/tienda/clientes/6/carrito/resumen?sede=LIMA' -Token $tCli
    # Solo se compra lo que agregó esta prueba: el carrito puede conservar productos de corridas anteriores
    # (p. ej. el lote LAB-* que Lucía perdió en la carrera), y esos se revalidarían y rechazarían con razón.
    $items = @($res.items | Where-Object { $_.sku -eq 'HIG-GEL-003' } | ForEach-Object { @{ sku = $_.sku; cantidad = $_.cantidad; precioAceptado = $_.precioVigente } })
    $clave = "prueba-rapida-$(Get-Date -Format 'yyyyMMddHHmmss')"
    $w = Invoke-Api -Metodo POST -Ruta '/api/tienda/checkout' -Token $tCli -Cuerpo @{ sede = 'LIMA'; items = $items } -Cabeceras @{ 'Idempotency-Key' = $clave }
    $pasos += "Web: $($w.pedido.codigo) $($w.pedido.estado) con pago $($w.pago.referencia)"
    $d = Invoke-Api -Metodo POST -Ruta "/pasarela/api/pagos/$($w.pago.referencia)/decidir" -Cuerpo @{ resultado = 'APROBADO' }
    $pasos += "Pasarela ficticia: $($d.pago.resultado); callback HTTP $($d.callback.status) -> pedido $($d.callback.respuesta.estadoPedido)"
    Start-Sleep -Seconds 4
    $ficha = Invoke-Api -Ruta '/api/crm/clientes/6' -Token $tEje
    $enCrm = @($ficha.pedidos | Where-Object { $_.codigo_pedido -eq $w.pedido.codigo }).Count -eq 1
    $n = Invoke-Api -Ruta "/api/notificaciones?referencia=$($w.pedido.codigo)" -Token $tEje
    $pasos += "CRM asoció $($w.pedido.codigo) a la ficha: $enCrm; notificaciones: $(@($n.items | ForEach-Object { $_.tipo + '=' + $_.estado }) -join ', ')"
    $pasos | ForEach-Object { Write-Ok $_ }
    $ruta = Save-Evidencia $Configuracion 'prueba-rapida' @{ escenario = 'prueba-rapida'; titulo = 'Pedido completo B2B y web (demo.ps1)'; configuracion = $Configuracion; fecha = (Get-Date).ToString('o')
        pasos = $pasos; pedidoB2B = $p.codigo; pedidoWeb = $w.pedido.codigo; conclusion = @{ cumple = $enCrm; resumen = "B2B $($p.codigo) ENTREGADO; web $($w.pedido.codigo) confirmado y asociado en el CRM" } }
    Write-Ok "Evidencia: $ruta"
}

function Invoke-Escenario([string]$Escenario, $Cuerpo = @{}) {
    Write-Paso "Escenario de laboratorio: $Escenario"
    $t = Get-Token 'demo.tecnico'
    $r = Invoke-Api -Metodo POST -Ruta "/lab/api/escenarios/$Escenario" -Token $t -Cuerpo $Cuerpo -Timeout 900
    $estado = if ($r.conclusion.cumple -eq $true) { 'CUMPLE' } elseif ($r.conclusion.cumple -eq $false) { 'NO CUMPLE' } else { 'VER DETALLE' }
    Write-Host "    $($r.titulo): $estado" -ForegroundColor $(if ($estado -eq 'CUMPLE') { 'Green' } else { 'Yellow' })
    @($r.observado) | ForEach-Object { if ($_) { Write-Host "      - $_" } }
    if ($r.criterios) { $r.criterios.PSObject.Properties | ForEach-Object { Write-Host ("      {0} {1}" -f $(if ($_.Value) { '[x]' } else { '[ ]' }), $_.Name) } }
    Write-Host "    Evidencia: $($r.archivo)"
    return $r
}

function Wait-Replica([string]$Contenedor, [int]$TimeoutS = 300) {
    Write-Host "    Esperando a que $Contenedor esté saludable..."
    $inicio = Get-Date
    while ((Get-SaludContenedor $Contenedor) -ne 'healthy') {
        if (((Get-Date) - $inicio).TotalSeconds -gt $TimeoutS) { throw "$Contenedor no quedó saludable; revise: docker logs $Contenedor" }
        Start-Sleep -Seconds 3
    }
    Write-Ok "$Contenedor saludable"
}

function Get-ClientesCarga {
    $n = Get-Docker compose -p higiepro exec -T higiepro-db psql -U higiepro -d higiepro -tAc "SELECT count(*) FROM crm.cliente WHERE codigo LIKE 'CARGA-C%'"
    return [int]("$n".Trim())
}

function Invoke-SemillaCarga {
    Write-Paso 'Semilla de carga REPRODUCIBLE: 2 000 productos, 5 000 clientes, 20 000 pedidos y 3 000 casos ficticios (prefijo CARGA-)'
    Invoke-Docker compose -p higiepro cp semillas/semilla-carga.sql higiepro-db:/tmp/semilla-carga.sql
    Invoke-Docker compose -p higiepro exec -T higiepro-db psql -v ON_ERROR_STOP=1 -U higiepro -d higiepro -f /tmp/semilla-carga.sql
    Write-Ok 'Semilla de carga lista (idempotente: si ya estaba aplicada no cambia nada)'
}

function Set-Configuracion([string]$Upstream, [string]$Bulkhead) {
    $env:HIGIEPRO_UPSTREAM_SERVERS = $Upstream
    $env:INVENTARIO_BULKHEAD_MAX = $Bulkhead
}

switch ($Accion) {
    'normal' {
        Write-Paso 'Configuración NORMAL: tienda, back-office, Keycloak, backend (1 réplica), PostgreSQL, worker, simuladores y laboratorio'
        Set-Configuracion $UpstreamNormal '10'
        Get-Docker compose -p higiepro --profile ha stop higiepro-backend-2 | Out-Null
        Get-Docker compose -p higiepro --profile ha rm -f higiepro-backend-2 | Out-Null
        if ($SinConstruir) { Invoke-Docker @Proyecto up -d } else { Invoke-Docker @Proyecto up -d --build }
        Wait-Salud
        Show-Urls
        Invoke-PruebaRapida 'NORMAL'
    }
    'prueba-rapida' { Invoke-PruebaRapida }
    'ha' {
        Write-Paso 'Configuración ALTA DISPONIBILIDAD: dos réplicas del backend detrás de Nginx (bulkhead 5 por réplica = 10 en total)'
        Set-Configuracion $UpstreamHa '5'
        # Cambio escalonado: 1) se agrega backend-2, 2) Nginx pasa a balancear entre ambas, 3) backend-1 se recrea con bulkhead 5
        # mientras backend-2 atiende. Así el cambio de configuración no interrumpe el servicio.
        Invoke-Docker compose -p higiepro --profile ha --profile lab up -d --no-deps higiepro-backend-2
        Wait-Replica 'higiepro-higiepro-backend-2-1'
        Invoke-Docker compose -p higiepro --profile ha --profile lab up -d --no-deps --force-recreate higiepro-proxy
        Invoke-Docker compose -p higiepro --profile ha --profile lab up -d --no-deps higiepro-backend-1
        Wait-Replica 'higiepro-higiepro-backend-1-1'
        Wait-Salud
        Write-Paso 'Distribución de 20 solicitudes por réplica (cabecera X-Instancia)'
        $cuenta = @{}
        1..20 | ForEach-Object { $i = (Invoke-Api -Ruta '/api/info').instancia; $cuenta[$i] = 1 + [int]$cuenta[$i] }
        $cuenta.GetEnumerator() | ForEach-Object { Write-Ok "$($_.Key): $($_.Value) solicitudes" }
        Write-Host '    Pruebe la caída de una réplica: .\demo.ps1 escenario alta-disponibilidad   (o desde el Laboratorio)'
    }
    'concurrencia' {
        Invoke-Escenario 'carrera' | Out-Null
        Invoke-Escenario 'carrera-linea-sin-stock' | Out-Null
        Invoke-Escenario 'idempotencia' | Out-Null
    }
    'carga' {
        $config = if ((Get-EstadoContenedor 'higiepro-higiepro-backend-2-1') -eq 'running') { 'HA' } else { 'NORMAL' }
        Write-Paso "Carga con k6: $Vus usuarios virtuales durante $Duracion (despliegue $config) por la entrada interna https://higiepro-proxy:8443"
        if ((Get-ClientesCarga) -eq 0) { Invoke-SemillaCarga }
        $dia = Get-Date -Format 'yyyyMMdd'
        $hora = Get-Date -Format 'HHmmss'
        New-Item -ItemType Directory -Force -Path "evidencias\${dia}_CARGA" | Out-Null
        Invoke-Docker compose -p higiepro --profile carga run --rm -e VUS=$Vus -e DURACION=$Duracion -e CONFIGURACION=$config -e "EVIDENCIA_BASE=/evidencias/${dia}_CARGA/${hora}" k6 run --quiet /scripts/rendimiento.js
        Write-Ok "Informe: evidencias\${dia}_CARGA\${hora}_carga-k6.md (y .json para el laboratorio)"
    }
    'degradado' {
        $t = Get-Token 'demo.tecnico'
        if ($Adaptador) {
            $servicio = if ($Adaptador -like 'MENSAJERIA*') { 'MENSAJERIA' } else { 'INVENTARIO' }
            Invoke-Api -Metodo POST -Ruta '/lab/api/proveedores/adaptador' -Token $t -Cuerpo @{ servicio = $servicio; adaptador = $Adaptador } | Out-Null
            Write-Ok "Adaptador de $servicio cambiado a $Adaptador (sin redesplegar)"
        } else {
            $clave = switch ($Proveedor) { 'mensajeria' { 'mensajeria_a' } 'inventario' { 'inventario_legado' } 'wms' { 'inventario_wms' } default { $Proveedor } }
            $r = Invoke-Api -Metodo POST -Ruta '/lab/api/proveedores/modo' -Token $t -Cuerpo @{ proveedor = $clave; modo = $Modo }
            Write-Ok "Simulador $clave en modo $($r.modo) desde $($r.fecha)"
            Write-Host '    Observe: Dashboard (fuentes), Notificaciones (PENDIENTE_REINTENTO) y https://localhost/simuladores/'
            Write-Host '    Recupere con: .\demo.ps1 degradado -Proveedor ' $Proveedor ' -Modo normal   o   .\demo.ps1 recuperar'
        }
    }
    'escenario' {
        if (-not $Nombre) { throw 'Indique el escenario, p. ej.: .\demo.ps1 escenario seguridad' }
        $cuerpo = $Parametros | ConvertFrom-Json
        if ($Parametros -eq '{}') {
            # Atajos legibles: -Proveedor/-Modo para resiliencia; -Falla/-Rolling para alta disponibilidad.
            if ($Nombre -eq 'resiliencia') { $cuerpo = @{ proveedor = $Proveedor; modo = $Modo } }
            if ($Nombre -eq 'alta-disponibilidad') { $cuerpo = @{ modo = $Falla; rolling = [bool]$Rolling } }
        }
        Invoke-Escenario $Nombre $cuerpo | Out-Null
    }
    'estado' {
        Invoke-Docker compose -p higiepro --profile ha --profile lab ps
        Show-Urls
    }
    'parar' {
        Write-Paso 'Deteniendo SOLO los contenedores del proyecto higiepro (los datos se conservan)'
        Invoke-Docker compose -p higiepro --profile ha --profile lab --profile carga stop
    }
    'recuperar' {
        Write-Paso 'Recuperando: inicia contenedores detenidos del proyecto, simuladores en modo normal, adaptadores por defecto y reloj ×1'
        Invoke-Docker compose -p higiepro --profile lab start
        $b2 = Get-EstadoContenedor 'higiepro-higiepro-backend-2-1'
        if ($b2 -eq 'exited') { Invoke-Docker compose -p higiepro --profile ha start higiepro-backend-2 }
        Wait-Salud
        $t = Get-Token 'demo.tecnico'
        $r = Invoke-Api -Metodo POST -Ruta '/lab/api/recuperar' -Token $t
        Write-Ok ("Acciones: " + (($r.acciones | ConvertTo-Json -Compress -Depth 4)))
    }
    'nueva-ejecucion' {
        $t = Get-Token 'demo.tecnico'
        $r = Invoke-Api -Metodo POST -Ruta '/lab/api/nueva-ejecucion' -Token $t
        Write-Ok "Ejecución $($r.ejecucion) preparada sin borrar datos (pedidos: $($r.estadoInicial.pedidos), clientes: $($r.estadoInicial.clientes)). Evidencia: $($r.archivo)"
    }
    'limpiar' {
        if (-not $Confirmar) { throw 'Esto elimina los contenedores y el volumen de datos higiepro-pgdata del proyecto. Repita con -Confirmar.' }
        Write-Paso 'Eliminando contenedores, red y volumen del proyecto higiepro (las evidencias en .\evidencias se conservan)'
        Invoke-Docker compose -p higiepro --profile ha --profile lab --profile carga down -v --remove-orphans
    }
    'semilla-carga' { Invoke-SemillaCarga }
    'certificado' {
        Write-Paso 'Confiar en la CA local de la demo (opcional; Windows mostrará una ventana de confirmación)'
        Import-Certificate -FilePath (Join-Path $PSScriptRoot 'infra\proxy\certs\higiepro-ca.crt') -CertStoreLocation Cert:\CurrentUser\Root | Out-Null
        Write-Ok 'CA importada en Cert:\CurrentUser\Root. Reinicie el navegador.'
    }
    'pruebas-ui' {
        Write-Paso 'Pruebas automatizadas de interfaz (Playwright): formularios, navegación por rol y pantalla móvil'
        Push-Location (Join-Path $PSScriptRoot 'pruebas\ui')
        try {
            if (-not (Test-Path node_modules)) { npm install --no-audit --no-fund; npx playwright install chromium }
            npx playwright test
        } finally { Pop-Location }
    }
    'matriz' {
        Write-Paso 'Matriz de cobertura: resultados SOLO desde evidencias/ y regeneración de docs\MATRIZ-COBERTURA.md'
        node docs/matriz/actualizar-resultados.mjs
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo actualizar resultados.json' }
        node docs/matriz/generar-matriz.mjs
        Write-Ok 'docs\MATRIZ-COBERTURA.md actualizada'
    }
    default {
        Get-Help $PSCommandPath -Detailed
    }
}
