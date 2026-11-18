"""自由穹幕参考网格独立数值计算；不启动应用、不执行产品或设备测试。"""
import json
from pathlib import Path
import numpy as np
from scipy.integrate import cumulative_trapezoid

R = 9.0
STEP = .08 * (.8 * 9 + .1) / (.8 * 1.75 + .1)
LEFT, RIGHT, BOTTOM, TOP = -38, 38, -13, 19
SHAPES = [(16, 10), (10, 16), (14, 10), (20, 12)]


def surface(power=6, linear=.1, degrees=100):
    v = np.linspace(BOTTOM * STEP, TOP * STEP, 25601)
    end = np.where(v >= 0, TOP * STEP, -BOTTOM * STEP)
    t = np.abs(v) / end
    beta = np.sign(v) * np.deg2rad(degrees) * end / ((TOP - BOTTOM) * STEP) * (linear * t + (1 - linear) * t**power)
    integral = cumulative_trapezoid(np.sin(beta), v, initial=0)
    integral -= np.interp(0, v, integral)
    r = R * np.exp(-integral / R)
    y = cumulative_trapezoid(r / R * np.cos(beta), v, initial=0)
    y -= np.interp(0, v, y)

    def point(x, z):
        x = np.asarray(x) * STEP
        z = np.asarray(z) * STEP
        rr, yy = np.interp(z, v, r), np.interp(z, v, y)
        return np.stack(np.broadcast_arrays(rr * np.sin(x / R), yy, R - rr * np.cos(x / R)), axis=-1)

    return point, float(np.min(r) / R)


def old_point(x, z):
    a = np.asarray(x) * 2 * np.arcsin(STEP / (2 * R))
    b = np.asarray(z) * np.deg2rad(100) / (TOP - BOTTOM)
    radius = STEP / (2 * np.sin(np.deg2rad(100) / (TOP - BOTTOM) / 2))
    return np.stack(np.broadcast_arrays(R * np.sin(a), radius * np.sin(b), R * (1 - np.cos(a)) + radius * (1 - np.cos(b))), axis=-1)


def length(p):
    return np.linalg.norm(p, axis=-1)


def measure(point, width=16, height=10):
    xx, yy = np.meshgrid(np.arange(LEFT, RIGHT - width + .01, .5), np.arange(BOTTOM, TOP - height + .01, .5))
    a, b, c, d = point(xx, yy), point(xx + width, yy), point(xx, yy + height), point(xx + width, yy + height)
    edges = [length(q) for q in [b - a, d - c, c - a, d - b]]
    w, h = (edges[0] + edges[1]) / 2, (edges[2] + edges[3]) / 2
    centre = [point(-width/2, -height/2), point(width/2, -height/2), point(-width/2, height/2), point(width/2, height/2)]
    w0 = (length(centre[1] - centre[0]) + length(centre[3] - centre[2])) / 2
    h0 = (length(centre[2] - centre[0]) + length(centre[3] - centre[1])) / 2
    angles = []
    for e, f in [(b-a, c-a), (a-b, d-b), (a-c, d-c), (b-d, c-d)]:
        angles.append(np.rad2deg(np.arccos(np.clip(np.sum(e*f, axis=-1) / length(e) / length(f), -1, 1))))
    # Also measure curved edges, separately from the stricter visible four-corner chord comparison.
    t = np.linspace(0, 1, 65)[:, None, None]
    curved = []
    for x, y in [(xx+t*width, yy), (xx+t*width, yy+height), (xx, yy+t*height), (xx+width, yy+t*height)]:
        curved.append(length(np.diff(point(x, y), axis=0)).sum(axis=0))
    curved_difference = max(np.max(abs(curved[0]-curved[1])/((curved[0]+curved[1])/2)), np.max(abs(curved[2]-curved[3])/((curved[2]+curved[3])/2)))
    return {
        'positions': int(xx.size),
        'corner_min_deg': float(np.min(angles)), 'corner_max_deg': float(np.max(angles)),
        'opposite_chord_difference_pct': 100*float(max(np.max(abs(edges[0]-edges[1])/w), np.max(abs(edges[2]-edges[3])/h))),
        'opposite_curved_edge_difference_pct': 100*float(curved_difference),
        'width_difference_from_center_pct': 100*float(np.max(abs(w/w0-1))),
        'height_difference_from_center_pct': 100*float(np.max(abs(h/h0-1))),
        'central_chord_width_m': float(w0), 'central_chord_height_m': float(h0),
    }, (xx, yy, np.max(abs(np.asarray(angles)-90), axis=0))


def rk4_error(degrees):
    """Compare production's 16 samples/cell + Hermite against a separate dense integral."""
    h = STEP/16
    count = (TOP-BOTTOM)*16+1
    zero = -BOTTOM*16
    table = np.zeros((count, 2)); table[zero] = [R, 0]

    def beta(v):
        end = (TOP if v >= 0 else BOTTOM)*STEP
        t = v/end
        return np.deg2rad(degrees)*end/((TOP-BOTTOM)*STEP)*(.1*t+.9*t**6)

    def derivative(v, p):
        return p[0]/R*np.array([-np.sin(beta(v)), np.cos(beta(v))])

    for direction, indices in [(1, range(zero, count-1)), (-1, range(zero, 0, -1))]:
        delta = h*direction
        for i in indices:
            v = (i-zero)*h; p = table[i]
            a = derivative(v, p); b = derivative(v+delta/2, p+a*delta/2)
            c = derivative(v+delta/2, p+b*delta/2); d = derivative(v+delta, p+c*delta)
            table[i+direction] = p+delta*(a+2*b+2*c+d)/6
    p, _ = surface(degrees=degrees)
    maximum = 0.
    for i in range(count-1):
        for t in [.0, .25, .5, .75, 1.]:
            v = (i+t-zero)*h; a, b = table[i], table[i+1]
            fitted = a*(2*t**3-3*t*t+1)+derivative((i-zero)*h, a)*h*(t**3-2*t*t+t)+b*(-2*t**3+3*t*t)+derivative((i+1-zero)*h, b)*h*(t**3-t*t)
            exact = p(0, v/STEP)
            maximum = max(maximum, float(np.linalg.norm(fitted-np.array([R-exact[2], exact[1]]))))
    return maximum


def view_balance(point, x, y, width=16, height=10):
    """Independent perspective projection; no production pose or cancellation formula is used."""
    eye = np.array([0., 0., R])
    bl, br, tl, tr = point(x, y), point(x+width, y), point(x, y+height), point(x+width, y+height)
    right = br-bl+tr-tl; right /= np.linalg.norm(right)
    up = tl-bl+tr-br; up /= np.linalg.norm(up)
    normal = np.cross(right, up)
    centre = point(x+width/2, y+height/2)
    plane_distance = np.dot(centre-eye, normal)
    midpoints, weights = [], []
    for t in np.linspace(0, 1, 5):
        upper, lower = point(x+width*t, y+height)-eye, point(x+width*t, y)-eye
        upper_n, lower_n = np.dot(upper, normal), np.dot(lower, normal)
        top = eye+upper*(plane_distance/upper_n)
        bottom = eye+lower*(plane_distance/lower_n)
        midpoints.append((np.dot(top-centre, up)+np.dot(bottom-centre, up))/2)
        weights.append((upper_n/np.linalg.norm(upper)*lower_n/np.linalg.norm(lower))**2)
    shift = float(np.average(midpoints, weights=weights))
    return {'column': x, 'row': y, 'width': width, 'height': height,
        'up_shift_world_m': shift, 'weighted_gap_difference_before_m': 2*shift,
        'weighted_gap_difference_after_m': float(2*np.average(np.asarray(midpoints)-shift, weights=weights))}


def main():
    output = Path('tmp'); output.mkdir(exist_ok=True)
    result = {'physical_radius_m': R, 'physical_central_step_m': STEP, 'sample_spacing_cells': .5, 'old_16x10': measure(old_point)[0], 'candidates_100deg': [], 'selected': {}}
    for power in [1, 3, 4, 5, 6, 8]:
        p, scale = surface(power)
        result['candidates_100deg'].append({'power': power, 'linear_fraction': .1, 'minimum_local_scale': scale, **measure(p)[0]})
    for degrees in [1, 100, 150, 200]:
        p, scale = surface(degrees=degrees)
        result['selected'][degrees] = {'minimum_local_scale': scale, 'rk4_hermite_max_world_error_m': rk4_error(degrees), 'blocks': {f'{w}x{h}': measure(p, w, h)[0] for w, h in SHAPES}}
    result['view_balance'] = {degrees: [view_balance(surface(degrees=degrees)[0], x, y) for x, y in [(-8, 9), (22, 9), (-8, -13)]] for degrees in [1, 100, 200]}
    (output/'canopy-grid-comparison.json').write_text(json.dumps(result, indent=2)+'\n')
    import matplotlib
    matplotlib.use('Agg')
    import matplotlib.pyplot as plt
    fig, axes = plt.subplots(1, 2, figsize=(12, 4), constrained_layout=True)
    for ax, (name, p) in zip(axes, [('Previous equal-edge grid', old_point), ('Conformal reference grid', surface()[0])]):
        _, (xx, yy, error) = measure(p)
        plot = ax.pcolormesh(xx+8, yy+5, error, shading='nearest', vmin=0, vmax=42, cmap='magma')
        ax.set(title=name, xlabel='16x10 block centre: column', ylabel='16x10 block centre: row')
        ax.set_aspect('equal')
    fig.colorbar(plot, ax=axes, label='Maximum four-corner angle error (degrees)')
    fig.savefig(output/'canopy-grid-comparison.svg')
    print(json.dumps(result, indent=2))


if __name__ == '__main__':
    main()
