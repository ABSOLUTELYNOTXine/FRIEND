# FRIEND offline behavior training

The mod records accepted demonstrations as JSON Lines under:

`<world>/friend-training/<training-owner-uuid>/session-*.jsonl`

Recent archives include a `trainingExample` object with the exact 34 input values, 13 target values and output mask used by the online model. Older archives do not contain this field and are skipped by the trainer.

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

`FHB2` is followed by little-endian integers for input count, first hidden layer, second hidden layer, output count, and a 64-bit gameplay sample count. The remaining bytes are float32 weights and biases in this order:

1. 34 × 64 input-to-hidden weights
2. 64 first-layer biases
3. 64 × 64 hidden-to-hidden weights
4. 64 second-layer biases
5. 64 × 13 hidden-to-output weights
6. 13 output biases

The current model has **7,245 trainable parameters**. Version 2 records the camera/head yaw separately from the body heading used by navigation; the trainer intentionally skips version 1 samples because their yaw feature had different semantics. It is a frame-level imitation model, not a full survival planner or a recurrent neural network. Increasing the layer width alone will not teach mining plans, crafting strategy, navigation, or long-term memory; those need their own data and task systems.

Keep volunteer archives private. They can contain gameplay positions, inventory contents, world state, and player identifiers.
