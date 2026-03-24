# Bus Rider Detection System — Architecture

## Overview
Zone-based BLE detection system using MOKO iBeacon hardware to detect when a passenger's phone enters or exits a specific bus, even when multiple buses are nearby.

## Hardware
- 4 MOKO BLE beacons per bus (front-left, front-right, rear-left, rear-right)
- Protocol: iBeacon
- UUID: shared fleet-level UUID
- Major: Bus ID (unique per bus)
- Minor: Position (0=FL, 1=FR, 2=RL, 3=RR)
- TX Power: -12 dBm (tune to -16 if needed)
- Interval: 300–500 ms

## Detection Logic
### Zone Detection (not triangulation)
Inside bus if:
- ≥ 2 beacons detected
- RSSI > -80 dBm (average)
- Sustained for 3–5 seconds

Outside bus if:
- ≤ 1 beacon OR RSSI < -85 dBm
- Sustained for 5–10 seconds

### Multi-Bus Disambiguation
When multiple buses are nearby, beacons are grouped by Major (bus ID).
Each bus gets a score: `score = beaconCount * 10 + (100 + avgRSSI)`
The bus with the highest score is selected as the candidate.

### State Machine
```
OUTSIDE → POSSIBLE_ENTER → INSIDE → POSSIBLE_EXIT → OUTSIDE
```

## API Payload
```json
{
  "bus_id": "1042",
  "event": "enter",
  "timestamp": "2026-03-20T20:00:00Z",
  "confidence": 0.92
}
```

## Setup Steps
1. Flash MOKO beacons with fleet UUID, Major=busId, Minor=position
2. Set `YOUR-FLEET-UUID-HERE` in iOS BeaconManager and Android BeaconScanService
3. Deploy backend: `cd backend && npm install && npm start`
4. Build iOS app on real device (BLE ranging requires physical hardware)
5. Build Android app with `./gradlew assembleDebug`
