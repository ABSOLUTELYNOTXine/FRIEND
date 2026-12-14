# FRIEND offline behavior training

The mod records accepted demonstrations as JSON Lines under:

`<world>/friend-training/<training-owner-uuid>/session-*.jsonl`

Version 3 archives include a `trainingExample` object with 88 input features, 23 target outputs and an output mask. Hotbar features describe presence, count, durability, tool, food and block roles in each of the nine slots; the label records either a specific new slot or hold-current-slot. Archives from versions 1 and 2 are skipped for the new offline trainer because they do not contain the previous-slot transition and hotbar semantic features.

## Train on Windows

Install Python 3.10 or newer, then install the CPU training dependencies:

```powershell
py -m pip install torch numpy
```

Copy the `friend-training` folder from the save into a working directory, then run from the repository root:

```powershell
py tools/train_behavior.py --data "D:\training\friend-training\OWNER-UUID" --output "config\friend\human-policy.bin"
```

You can also point `--data` at one JSONL session. The script uses chronological training/validation split, reports both losses, applies early stopping, and writes a metadata JSON beside the binary.

Copy the exported `human-policy.bin` to the Minecraft instance's `config\friend\human-policy.bin`. The mod reads it on agent creation or entity load. The binary contains a format marker and layer sizes; a wrong or truncated file is rejected.

## Model format

`FHB3` is followed by little-endian integers for input count, first hidden layer, second hidden layer, output count, and a 64-bit gameplay sample count. The remaining bytes are float32 weights and biases in this order:

1. 88 × 64 input-to-hidden weights
2. 64 first-layer biases
3. 64 × 64 hidden-to-hidden weights
4. 64 second-layer biases
5. 64 × 23 hidden-to-output weights
6. 23 output biases

The current model has **11,351 trainable parameters**. The output head includes nine hotbar choices plus a hold action. The model observes the semantic roles of items in every hotbar slot, so switching can be learned from actual player transitions rather than the selected slot being copied as an input. It remains a frame-level imitation model, not a full survival planner or a recurrent neural network. Increasing the layer width alone will not teach mining plans, crafting strategy, navigation, or long-term memory; those need their own data and task systems.

Keep volunteer archives private. They can contain gameplay positions, inventory contents, world state, and player identifiers.
