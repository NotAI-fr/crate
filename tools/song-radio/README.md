# Song radio trial

Not part of the app. `analyse` measures how songs sound, with [bliss](https://github.com/Polochon-street/bliss-rs) (GPL-3.0).
`radio.py` turns the measurements and tags into sample queues.

    analyse/target/release/an <music folder> all.json <threads> [how many songs]
    python3 radio.py <folder with all.json and tags.json> eval
