#!/usr/bin/env python3
"""Train the FRIEND frame-level behavior policy from JSONL demonstration archives."""

from __future__ import annotations

import argparse
import json
import math
import struct
import sys
from pathlib import Path
from typing import Any

try:
    import numpy as np
    import torch
    from torch import nn
    from torch.utils.data import DataLoader, TensorDataset
except ImportError as exc:
    raise SystemExit(
        "Missing training dependency. Run: python -m pip install torch numpy"
    ) from exc


INPUT_COUNT = 88
HIDDEN_1 = 64
HIDDEN_2 = 64
OUTPUT_COUNT = 23
MAGIC = b"FHB3"


class BehaviorNetwork(nn.Module):
    def __init__(self) -> None:
        super().__init__()
        self.layers = nn.Sequential(
            nn.Linear(INPUT_COUNT, HIDDEN_1),
            nn.Tanh(),
            nn.Linear(HIDDEN_1, HIDDEN_2),
            nn.Tanh(),
            nn.Linear(HIDDEN_2, OUTPUT_COUNT),
            nn.Tanh(),
        )

    def forward(self, features: torch.Tensor) -> torch.Tensor:
        return self.layers(features)


def find_archives(data_path: Path) -> list[Path]:
    if data_path.is_file():
        return [data_path]
    if not data_path.is_dir():
        raise SystemExit(f"Training data path does not exist: {data_path}")
    files = sorted(data_path.rglob("session-*.jsonl"))
    if not files:
        files = sorted(data_path.rglob("*.jsonl"))
    if not files:
        raise SystemExit(f"No JSONL training archives found under: {data_path}")
    return files


def parse_example(record: dict[str, Any], source: Path, line_number: int):
    raw = record.get("trainingExample")
    if not raw:
        return None
    try:
        example = json.loads(raw) if isinstance(raw, str) else raw
        if example.get("version") != 3:
            return None
        features = np.asarray(example["input"], dtype=np.float32)
        target = np.asarray(example["target"], dtype=np.float32)
        mask = np.asarray(example["mask"], dtype=np.bool_)
    except (TypeError, ValueError, KeyError, json.JSONDecodeError):
        return None

    if features.shape != (INPUT_COUNT,):
        return None
    if target.shape != (OUTPUT_COUNT,) or mask.shape != (OUTPUT_COUNT,):
        return None
    if not mask.any() or not np.isfinite(features).all() or not np.isfinite(target).all():
        return None

    return features, target, mask


def load_dataset(files: list[Path]):
    samples = []
    gameplay_count = 0
    inventory_count = 0
    malformed = 0

    for archive in files:
        try:
            with archive.open("r", encoding="utf-8") as stream:
                for line_number, line in enumerate(stream, start=1):
                    if not line.strip():
                        continue
                    try:
                        record = json.loads(line)
                    except json.JSONDecodeError:
                        malformed += 1
                        continue
                    parsed = parse_example(record, archive, line_number)
                    if parsed is None:
                        malformed += 1
                        continue
                    features, target, mask = parsed
                    samples.append((features, target, mask))
                    if mask[:7].any() or mask[11] or mask[12]:
                        gameplay_count += 1
                    else:
                        inventory_count += 1
        except OSError as exc:
            print(f"Warning: could not read {archive}: {exc}", file=sys.stderr)

    if len(samples) < 100:
        raise SystemExit(
            f"Only {len(samples)} usable examples found. "
            "Need at least 100 examples with trainingExample data."
        )

    return samples, gameplay_count, inventory_count, malformed


def split_by_time(samples, validation_fraction: float):
    split_index = int(round(len(samples) * (1.0 - validation_fraction)))
    split_index = min(max(split_index, 1), len(samples) - 1)
    return samples[:split_index], samples[split_index:]


def make_loader(samples, batch_size: int, shuffle: bool):
    features = torch.tensor(np.stack([item[0] for item in samples]), dtype=torch.float32)
    targets = torch.tensor(np.stack([item[1] for item in samples]), dtype=torch.float32)
    masks = torch.tensor(np.stack([item[2] for item in samples]), dtype=torch.float32)
    dataset = TensorDataset(features, targets, masks)
    return DataLoader(dataset, batch_size=batch_size, shuffle=shuffle, drop_last=False)


def masked_loss(prediction: torch.Tensor, target: torch.Tensor, mask: torch.Tensor):
    weights = torch.ones_like(mask)
    positive_hotbar_choice = target[:, 13:22] > 0.0
    weights[:, 13:22] = torch.where(positive_hotbar_choice, 6.0, 1.0)
    weighted_mask = mask * weights
    squared_error = (prediction - target).square() * weighted_mask
    return squared_error.sum() / weighted_mask.sum().clamp_min(1.0)


def evaluate(model, loader, device):
    model.eval()
    total_loss = 0.0
    batches = 0
    with torch.no_grad():
        for features, target, mask in loader:
            features = features.to(device)
            target = target.to(device)
            mask = mask.to(device)
            prediction = model(features)
            total_loss += float(masked_loss(prediction, target, mask).item())
            batches += 1
    return total_loss / max(1, batches)


def export_policy(model, output_path: Path, gameplay_samples: int):
    state = model.state_dict()
    layers = [state["layers.0.weight"], state["layers.0.bias"],
              state["layers.2.weight"], state["layers.2.bias"],
              state["layers.4.weight"], state["layers.4.bias"]]
    arrays = [tensor.detach().cpu().numpy().astype("<f4", copy=False) for tensor in layers]
    header = struct.pack(
        "<4sIIIIQ",
        MAGIC,
        INPUT_COUNT,
        HIDDEN_1,
        HIDDEN_2,
        OUTPUT_COUNT,
        int(gameplay_samples),
    )
    output_path.parent.mkdir(parents=True, exist_ok=True)
    temporary = output_path.with_suffix(output_path.suffix + ".tmp")
    with temporary.open("wb") as stream:
        stream.write(header)
        for array in arrays:
            stream.write(array.tobytes(order="C"))
        stream.flush()
    temporary.replace(output_path)


def main():
    parser = argparse.ArgumentParser(
        description="Train a FRIEND policy and export config/friend/human-policy.bin"
    )
    parser.add_argument("--data", type=Path, required=True,
                        help="World friend-training folder or one session JSONL file")
    parser.add_argument("--output", type=Path,
                        default=Path("config/friend/human-policy.bin"))
    parser.add_argument("--epochs", type=int, default=60)
    parser.add_argument("--batch-size", type=int, default=256)
    parser.add_argument("--validation-fraction", type=float, default=0.15)
    parser.add_argument("--learning-rate", type=float, default=0.001)
    parser.add_argument("--patience", type=int, default=8)
    parser.add_argument("--seed", type=int, default=20261214)
    args = parser.parse_args()

    if args.epochs < 1 or args.batch_size < 1 or args.patience < 1:
        raise SystemExit("epochs, batch-size and patience must be positive")
    if not 0.05 <= args.validation_fraction <= 0.4:
        raise SystemExit("validation-fraction must be between 0.05 and 0.4")

    torch.manual_seed(args.seed)
    np.random.seed(args.seed)
    torch.set_num_threads(max(1, min(8, torch.get_num_threads())))
    device = torch.device("cpu")

    files = find_archives(args.data)
    samples, gameplay_count, inventory_count, malformed = load_dataset(files)
    train_samples, validation_samples = split_by_time(samples, args.validation_fraction)

    train_loader = make_loader(train_samples, args.batch_size, True)
    validation_loader = make_loader(validation_samples, args.batch_size, False)

    model = BehaviorNetwork().to(device)
    parameter_count = sum(parameter.numel() for parameter in model.parameters())
    optimizer = torch.optim.AdamW(
        model.parameters(), lr=args.learning_rate, weight_decay=1.0e-5
    )

    best_loss = math.inf
    best_state = None
    epochs_without_improvement = 0

    print(f"Archives: {len(files)}")
    print(f"Usable examples: {len(samples)} (gameplay={gameplay_count}, inventory={inventory_count})")
    print(f"Skipped malformed/old-format rows: {malformed}")
    print(f"Chronological split: train={len(train_samples)}, validation={len(validation_samples)}")
    print(f"Architecture: {INPUT_COUNT}->{HIDDEN_1}->{HIDDEN_2}->{OUTPUT_COUNT} (9 hotbar choices + hold)")
    print(f"Trainable parameters: {parameter_count}")

    for epoch in range(1, args.epochs + 1):
        model.train()
        train_loss_total = 0.0
        train_batches = 0
        for features, target, mask in train_loader:
            features = features.to(device)
            target = target.to(device)
            mask = mask.to(device)
            optimizer.zero_grad(set_to_none=True)
            prediction = model(features)
            loss = masked_loss(prediction, target, mask)
            loss.backward()
            nn.utils.clip_grad_norm_(model.parameters(), max_norm=1.0)
            optimizer.step()
            train_loss_total += float(loss.item())
            train_batches += 1

        train_loss = train_loss_total / max(1, train_batches)
        validation_loss = evaluate(model, validation_loader, device)
        print(f"epoch={epoch:03d} train_loss={train_loss:.6f} validation_loss={validation_loss:.6f}")

        if validation_loss < best_loss:
            best_loss = validation_loss
            best_state = {key: value.detach().clone() for key, value in model.state_dict().items()}
            epochs_without_improvement = 0
        else:
            epochs_without_improvement += 1
            if epochs_without_improvement >= args.patience:
                print("Early stopping: validation loss did not improve.")
                break

    if best_state is None:
        raise SystemExit("Training did not produce a valid model.")
    model.load_state_dict(best_state)
    export_policy(model, args.output, gameplay_count)

    metadata = {
        "format": "FHB3",
        "inputs": INPUT_COUNT,
        "hidden_layers": [HIDDEN_1, HIDDEN_2],
        "outputs": OUTPUT_COUNT,
        "parameters": parameter_count,
        "samples": len(samples),
        "gameplay_samples": gameplay_count,
        "inventory_samples": inventory_count,
        "validation_loss": best_loss,
        "archives": [str(path) for path in files],
        "weight_file": str(args.output),
    }
    metadata_path = args.output.with_suffix(".json")
    metadata_path.write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    print(f"Exported policy: {args.output}")
    print(f"Validation loss: {best_loss:.6f}")
    print(f"Metadata: {metadata_path}")


if __name__ == "__main__":
    main()
