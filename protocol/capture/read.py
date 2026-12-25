"""Reads the reference files of the fight capture contract. Needs only the standard library.

    python protocol/capture/read.py
"""

import struct
import uuid
from pathlib import Path

REFERENCE = Path(__file__).resolve().parent / "reference"


class Cursor:
    def __init__(self, data):
        self.data = data
        self.position = 0

    def take(self, layout):
        values = struct.unpack_from("<" + layout, self.data, self.position)
        self.position += struct.calcsize("<" + layout)
        return list(values)

    def u8(self):
        return self.take("B")[0]

    def varint(self):
        value = 0
        for shift in range(0, 35, 7):
            part = self.u8()
            value |= (part & 0x7F) << shift
            if part < 0x80:
                return value - (1 << 32) if value >= 1 << 31 else value
        raise ValueError("varint is too long")

    def string(self):
        length = self.varint()
        text = self.data[self.position:self.position + length]
        if len(text) != length:
            raise ValueError("string is cut")
        self.position += length
        return text.decode("utf-8")

    def done(self):
        return self.position >= len(self.data)


def anchor(cursor, states):
    fields = cursor.take("q")
    fields += [cursor.varint(), cursor.varint(), cursor.u8()]
    fields += cursor.take("dddff") + [cursor.u8()]
    targets = []
    for _ in range(cursor.u8()):
        target = [cursor.u8(), cursor.varint(), cursor.string()]
        target += cursor.take("dddBf") + [cursor.varint() - 1]
        targets.append(target)
    return fields + [targets]


def movement(cursor, states):
    flags = cursor.u8()
    fields = [flags]
    if flags & 1:
        fields += cursor.take("ddd")
    if flags & 2:
        fields += cursor.take("ff")
    return fields


def use_item(cursor, states):
    fields = [cursor.u8(), cursor.varint()]
    present = cursor.u8()
    return fields + [present] + (cursor.take("ff") if present else [])


def interact(cursor, states):
    fields = [cursor.varint(), cursor.u8()]
    present = cursor.u8()
    return fields + [present] + (cursor.take("fff") if present else [])


def target_state(cursor, states):
    index, mask = cursor.u8(), cursor.u8()
    fields = [index, mask]
    if mask & 1:
        fields.append(cursor.u8())
    if mask & 2:
        fields += cursor.take("f")
    if mask & 4:
        fields.append(cursor.varint() - 1)
    return fields


def teleport(cursor, states):
    side = cursor.u8()
    fields = [side, cursor.varint()]
    if side == 0:
        fields += cursor.take("dddff") + [cursor.varint()]
    return fields


def block_state(cursor, states):
    number = cursor.varint()
    if number == len(states):
        states.append(cursor.string())
    return states[number]


def block_snapshot(cursor, states):
    fields = [cursor.string()] + cursor.take("iii")
    width, height, depth = cursor.take("BBB")
    palette = [cursor.string() for _ in range(cursor.varint())]
    cells = []
    while len(cells) < width * height * depth:
        length = cursor.varint()
        if length <= 0 or len(cells) + length > width * height * depth:
            raise ValueError("bad run")
        cells += [palette[cursor.u8()]] * length
    return fields + [(width, height, depth), palette, cells]


EVENTS = {
    1: ("anchor", anchor),
    2: ("movement", movement),
    3: ("tick_end", lambda c, s: []),
    4: ("input", lambda c, s: [c.u8()]),
    5: ("attack", lambda c, s: [c.varint(), c.u8()]),
    6: ("swing", lambda c, s: [c.u8()]),
    7: ("interact", interact),
    8: ("use_item", use_item),
    9: ("placement", lambda c, s: c.take("iiiBfffBB") + [c.varint()]),
    10: ("digging", lambda c, s: c.take("BiiiB") + [c.varint()]),
    11: ("slot", lambda c, s: [c.u8()]),
    12: ("window_click", lambda c, s: c.take("BhBB")),
    13: ("window_close", lambda c, s: c.take("BB")),
    14: ("player_action", lambda c, s: [c.u8()]),
    20: ("marker_sent", lambda c, s: [c.varint(), c.u8()]),
    21: ("marker_acked", lambda c, s: [c.varint()]),
    22: ("target_appeared", lambda c, s: [c.u8(), c.varint(), c.string()] + c.take("ddd")),
    23: ("target_moved", lambda c, s: c.take("Bhhh")),
    24: ("target_teleported", lambda c, s: c.take("Bddd") + [c.varint()]),
    25: ("target_removed", lambda c, s: [c.u8(), c.varint(), c.u8()]),
    26: ("target_state", target_state),
    27: ("knockback", lambda c, s: c.take("ddd")),
    28: ("teleport", teleport),
    29: ("entity_status", lambda c, s: c.take("BB")),
    30: ("bundle", lambda c, s: []),
    31: ("block_ack", lambda c, s: [c.varint()]),
    32: ("block_change", lambda c, s: c.take("iii") + [block_state(c, s)]),
    33: ("block_snapshot", block_snapshot),
    34: ("world", lambda c, s: [c.string()] + c.take("iiB")),
    35: ("held_item", lambda c, s: [c.u8(), c.string()] + c.take("f")),
    36: ("gap", lambda c, s: [c.u8(), c.varint()]),
}


def segment(data):
    """Events of one segment as (name, time in 0.1 ms since the first event, cancelled, fields)."""
    cursor = Cursor(data)
    states = []
    events = []
    time = 0
    while not cursor.done():
        kind = cursor.u8()
        time += cursor.varint()
        name, read = EVENTS[kind & 0x7F]
        events.append((name, time, kind >= 0x80, read(cursor, states)))
    return events


class Table:
    """A FlatBuffers table; fields are numbered in the order of the schema."""

    def __init__(self, data, position):
        self.data = data
        self.position = position
        self.vtable = position - self.at("i", position)

    @classmethod
    def root(cls, data):
        return cls(data, struct.unpack_from("<I", data, 0)[0])

    def at(self, layout, position):
        return struct.unpack_from("<" + layout, self.data, position)[0]

    def find(self, field):
        entry = 4 + 2 * field
        if entry >= self.at("H", self.vtable):
            return 0
        offset = self.at("H", self.vtable + entry)
        return self.position + offset if offset else 0

    def scalar(self, field, layout):
        position = self.find(field)
        return self.at(layout, position) if position else 0

    def id128(self, field):
        position = self.find(field)
        high, low = struct.unpack_from("<QQ", self.data, position)
        return uuid.UUID(int=(high << 64) | low)

    def follow(self, field):
        position = self.find(field)
        return position + self.at("I", position) if position else 0

    def table(self, field):
        position = self.follow(field)
        return Table(self.data, position) if position else None

    def bytes(self, field):
        position = self.follow(field)
        if not position:
            return b""
        return self.data[position + 4:position + 4 + self.at("I", position)]

    def string(self, field):
        return self.bytes(field).decode("utf-8")

    def elements(self, field):
        position = self.follow(field)
        if not position:
            return []
        return [position + 4 + 4 * index for index in range(self.at("I", position))]

    def tables(self, field):
        return [Table(self.data, item + self.at("I", item)) for item in self.elements(field)]

    def strings(self, field):
        result = []
        for item in self.elements(field):
            start = item + self.at("I", item)
            result.append(self.data[start + 4:start + 4 + self.at("I", start)].decode("utf-8"))
        return result


def batch(data):
    root = Table.root(data)
    return {
        "schema": root.scalar(0, "H"),
        "events_format": root.scalar(1, "H"),
        "session": root.id128(2),
        "seq": root.scalar(3, "I"),
        "player": root.id128(4),
        "server_protocol": root.scalar(5, "i"),
        "client_protocol": root.scalar(6, "i"),
        "profile": root.scalar(7, "B"),
        "signals": root.scalar(8, "Q"),
        "dropped": root.scalar(9, "I"),
        "fight": root.scalar(10, "I"),
        "last": bool(root.scalar(11, "B")),
        "ticks": root.scalar(12, "H"),
        "segments": [
            {
                "index": item.scalar(0, "I"),
                "start": item.scalar(1, "Q"),
                "flags": item.scalar(2, "B"),
                "data": item.bytes(3),
            }
            for item in root.tables(13)
        ],
    }


def response(data):
    root = Table.root(data)
    flag = root.table(2)
    return {
        "schema": root.scalar(0, "H"),
        "mode": root.scalar(1, "B"),
        "flag": None if flag is None else {
            "case_id": flag.string(0),
            "level": flag.scalar(1, "B"),
            "rules": flag.strings(2),
            "attacks": flag.scalar(3, "I"),
            "fights": flag.scalar(4, "I"),
            "release": flag.string(5),
        },
    }


def expect(actual, expected):
    if actual != expected:
        raise AssertionError(f"expected {expected!r}, got {actual!r}")


def main():
    events = segment((REFERENCE / "segment-v1.bin").read_bytes())
    names = {name for name, _, _, _ in events}
    expect(names, {name for name, _ in EVENTS.values()})
    expect(events[-1][0], "gap")
    expect(any(name == "attack" and cancelled for name, _, cancelled, _ in events), True)
    expect([fields[-1] for name, _, _, fields in events if name == "block_change"], ["minecraft:obsidian"] * 2)

    request = batch((REFERENCE / "batch-v1.bin").read_bytes())
    expect(request["schema"], 1)
    expect(request["events_format"], 1)
    expect(request["session"], uuid.UUID("01234567-89ab-cdef-fedc-ba9876543210"))
    expect(request["seq"], 7)
    expect(request["player"], uuid.UUID("00112233-4455-6677-8899-aabbccddeeff"))
    expect((request["server_protocol"], request["client_protocol"], request["profile"]), (754, 754, 3))
    expect((request["signals"], request["dropped"], request["fight"]), (2047, 40, 2))
    expect((request["last"], request["ticks"]), (True, 1))
    expect([(s["index"], s["start"], s["flags"]) for s in request["segments"]], [(3, 123456, 3)])
    expect(segment(request["segments"][0]["data"]), events)

    answer = response((REFERENCE / "response-v1.bin").read_bytes())
    expect(answer, {
        "schema": 1,
        "mode": 1,
        "flag": {
            "case_id": "case-1",
            "level": 2,
            "rules": ["rule-a", "rule-b"],
            "attacks": 40,
            "fights": 3,
            "release": "r1",
        },
    })

    print(f"OK: {len(events)} events, {len(names)} kinds, batch and response read")


if __name__ == "__main__":
    main()
