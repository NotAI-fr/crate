"""Makes style.bin, the model that style.rs runs.

It is mn04_as from EfficientAT by Florian Schmid and others (MIT licence, see style-licence.txt next to it):
https://github.com/fschmid56/EfficientAT. Get that repository and mn04_as_mAP_432.pt from its releases.
Needs PyTorch. Use: python model.py <EfficientAT folder> <mn04_as_mAP_432.pt> <style.bin>
"""
import os
import struct
import sys

import numpy as np
import torch
from torch import nn

folder, weights, target = map(os.path.abspath, sys.argv[1:])
sys.path.insert(0, folder)
# It reads files from there.
os.chdir(folder)
from models.mn.block_types import InvertedResidual  # noqa: E402
from models.mn.model import get_model  # noqa: E402

model = get_model(width_mult=0.4)
model.load_state_dict(torch.load(weights, map_location='cpu', weights_only=True))
model.eval()
out = [b'CRS1']


def numbers(tensor):
    out.append(tensor.detach().numpy().astype('<f2').tobytes())


def conv(layer, norm):
    # What the normalisation does can be done by the weights before it.
    scale = norm.weight / torch.sqrt(norm.running_var + norm.eps)
    out.append(struct.pack('<B5H', 1, layer.in_channels, layer.out_channels, layer.kernel_size[0], layer.stride[0], layer.groups))
    numbers(layer.weight * scale[:, None, None, None])
    numbers(norm.bias - norm.running_mean * scale)


def activation(layer):
    out.append(bytes([{nn.ReLU: 2, nn.Hardswish: 3}[type(layer)]]))


def attention(layer):
    one, = layer.conc_se_layers
    out.append(struct.pack('<B2H', 4, one.fc1.in_features, one.fc1.out_features))
    for part in (one.fc1, one.fc2):
        numbers(part.weight)
        numbers(part.bias)


def walk(layers):
    for layer in layers:
        if isinstance(layer, InvertedResidual):
            if layer.use_res_connect:
                out.append(bytes([5]))
            walk(layer.block)
            if layer.use_res_connect:
                out.append(bytes([6]))
        elif isinstance(layer, nn.Sequential):
            parts = list(layer)
            conv(parts[0], parts[1])
            if len(parts) > 2:
                activation(parts[2])
        else:
            attention(layer)


walk(model.features)
with open(target, 'wb') as file:
    file.write(b''.join(out))
