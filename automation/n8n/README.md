# Avisos de cuenta con n8n (local)

Este flujo de demostración envía avisos por correo para `account.login`, `account.registration`, `owner.registration_request` y `employee.invitation`. El BFF llama al webhook después de completar OIDC y cuando se envía una solicitud/invitación desde la vista local. Nunca se envían contraseñas ni tokens a n8n.

## Levantar n8n y el buzón local

Desde la raíz del repositorio:

```powershell
docker compose -f docker-compose.local.yml --env-file .env.local --profile automation up -d n8n mailpit
```

- n8n: <http://localhost:5678>
- Buzón de pruebas Mailpit: <http://localhost:8025>
- SMTP de Mailpit: host `mailpit`, puerto `1025`, sin usuario/contraseña, TLS apagado.

Al abrir n8n por primera vez, crea la cuenta local de administrador. Importa `account-notifications.json`, abre el nodo **Enviar aviso por correo** y asígnale una credencial SMTP con los datos de Mailpit. Guarda y activa el flujo. Mailpit captura el correo localmente y no lo entrega a un buzón externo.

## Conectar el BFF

Reinicia el BFF con:

```powershell
$env:N8N_EVENTS_WEBHOOK_URL = 'http://127.0.0.1:5678/webhook/account-events'
npm run dev:bff --workspace apps/web
```

Para probar el nodo mientras el flujo está inactivo, usa la URL de prueba de n8n (`/webhook-test/account-events`) y luego vuelve a la URL de producción local al activarlo. Los eventos de email se intentan en segundo plano; si n8n no responde, el login y las vistas no se bloquean.

La configuración usa puertos enlazados a `127.0.0.1` y sirve para desarrollo local. Para QA/producción se requieren HTTPS, autenticación del webhook y credenciales SMTP reales guardadas en el gestor de credenciales de n8n.
