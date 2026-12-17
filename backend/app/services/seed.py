"""Initial template catalogue (idempotent). Admins add more from the dashboard."""
from __future__ import annotations

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import Template

PHOTO_TEMPLATES = [
    ("romantic-proposal", "Romantic proposal", "romance"),
    ("african-wedding", "African wedding", "family_drama"),
    ("office-comedy", "Office comedy", "workplace_comedy"),
    ("police-interrogation", "Police interrogation", "crime_mystery"),
    ("job-interview", "Job interview", "workplace_comedy"),
    ("family-argument", "Family argument", "family_drama"),
    ("hospital-comedy", "Hospital comedy", "comedy"),
    ("village-comedy", "Village comedy", "african_village"),
    ("restaurant-conversation", "Restaurant conversation", "relationship_drama"),
    ("courtroom-drama", "Courtroom drama", "crime_mystery"),
    ("school-comedy", "School comedy", "comedy"),
    ("rich-vs-poor", "Rich versus poor", "family_drama"),
    ("unexpected-reunion", "Unexpected reunion", "relationship_drama"),
    ("superhero-transformation", "Superhero transformation", "fantasy"),
    ("birthday-surprise", "Birthday surprise", "comedy"),
    ("relationship-misunderstanding", "Relationship misunderstanding", "relationship_drama"),
    ("taxi-conversation", "Taxi conversation", "comedy"),
    ("business-meeting", "Business meeting", "workplace_comedy"),
    ("marriage-counselling", "Marriage counselling", "relationship_drama"),
    ("emotional-love-story", "Emotional love story", "romance"),
]

DRAMA_TEMPLATES = [
    ("secret-billionaire", "The Secret Billionaire", "romance",
     "A wealthy businessman pretends to be a poor security guard to discover whether his "
     "girlfriend truly loves him."),
    ("village-inheritance", "The Village Inheritance", "african_village",
     "Three siblings return to their grandmother's village to discover who she really left "
     "the family land to."),
    ("wrong-number", "Wrong Number", "comedy",
     "A misdialled call leads two strangers into a week of hilarious misunderstandings."),
    ("night-shift", "Night Shift", "thriller",
     "A hospital night nurse notices the same patient admitted three nights in a row."),
    ("first-day", "First Day", "workplace_comedy",
     "An intern accidentally becomes the CEO's assistant on her very first day."),
]


def seed_templates(db: Session) -> int:
    existing = set(db.scalars(select(Template.slug)).all())
    n = 0
    for slug, title, genre in PHOTO_TEMPLATES:
        if slug in existing:
            continue
        db.add(Template(slug=slug, kind="photo", title=title, category=genre,
                        description=f"Upload photos and star in a {title.lower()} scene.",
                        data={"genre": genre, "characters": 2, "duration_s": 30,
                              "idea": f"A short {title.lower()} scene between two characters.",
                              "default_style": "cinematic_realistic"}))
        n += 1
    for slug, title, genre, idea in DRAMA_TEMPLATES:
        if slug in existing:
            continue
        db.add(Template(slug=slug, kind="drama", title=title, category=genre, description=idea,
                        is_featured=True, data={"genre": genre, "idea": idea, "duration_s": 60,
                                                "default_style": "cinematic_realistic"}))
        n += 1
    db.commit()
    return n
