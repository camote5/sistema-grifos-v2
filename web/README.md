# web/ — Panel administrativo (Django)

Responsable: **Mia Castillo** (Web)

Python 3.14 · Django · PostgreSQL

## Levantarlo

```bash
cd web
python -m venv .venv && source .venv/bin/activate   # Windows: .venv\Scripts\activate
pip install -r requirements.txt
python manage.py migrate
python manage.py runserver                          # http://localhost:8000
```

Consume la API de `api/`. La URL se configura en la variable `API_BASE_URL` del `.env`.

> Pendiente: el proyecto base se crea en **GRIFO-14**.
