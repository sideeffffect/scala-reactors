# LF playground: Furuta pendulum (modal controller)

> Source: https://github.com/lf-lang/playground-lingua-franca/tree/6823f3a/examples/C/src/modal_models/FurutaPendulum
> Collected: 2026-12-19
> Published: playground-lingua-franca main at commit 6823f3a (2026-11-18; living source)

Verbatim copies of the files below. Untrusted third-party code; read only.

## modal_models/FurutaPendulum/README.md

````markdown
# Furuta Pendulum

A [Furuta pendulum](https://en.wikipedia.org/wiki/Furuta_pendulum) is a classic control system problem often used to teach feedback control. 
It consists of a vertical shaft driven by motor, a fixed arm extending out at 90 degrees from the top of the shaft, and a pendulum at the end of the arm.
The goal is to rotate the shaft to impart enough energy to the pendulum that it swings up, to then catch the pendulum and balance it so that the pendulum remains above the arm.
Each of these steps requires a different control behavior, which makes a controller a prime candidate for a modal model.

The example here replicates [a solution by Eker et al.](https://ptolemy.berkeley.edu/papers/02/IFAC/IFAC.pdf)
It uses a simple forward-Euler simulation of an actual pendulum and the control logic provided by Eker et al. to implement a modal controller in Lingua Franca.

The program is configured to automatically plot the results of the simulation.


## Prerequisites

The executable examples use a custom build script that compiles the program, as usual, but also executes the program and processes its output to generate and open a plot. 
It relies on [cmake](https://cmake.org/) and [gnuplot](http://www.gnuplot.info/) being available on the PATH.

The script automatically opens the resulting plot.
By default it uses the 'open' command on MacOS and 'xdg-open' on Linux.
If this command is not available on your system you have to adjust the script ('openPDF' variable).


## Summary of the Examples

* **[FurutaPendulum](FurutaPendulum.lf)**:
This is the primary example. 
It uses the modal controller and the simulation to illustrate a 3 second run of a Furuta pendulum and plots the results.

* **[FurutaPendulumDisturbance](FurutaPendulumDisturbance.lf)**:
In this example, the pendulum simulation is run for 5 seconds with an external disturbance introduced at 3 seconds that will move the pendulum out of its upright position and requires re-balancing of the controller.


### Involved Models

* **[PendulumController](PendulumController.lf)**:
The controller implementation using modes to separate the control logic.

* **[PendulumSimulation](PendulumSimulation.lf)**:
The simulation implementation based on a simple forward-Euler simulation by Eker et al.

* **[Print](Print.lf)**:
A utility reactor that prints the state of the pendulum into a csv file.
````

## modal_models/FurutaPendulum/FurutaPendulum.lf

```lf
/**
 * A simulation of a Furuta pendulum with a modal controller based on the Ptolemy II model
 * constructed by Johan Eker and described in this paper:
 *
 * J. Liu, J. Eker, J. W. Janneck, and E. A. Lee, “Realistic simulations of embedded control
 * systems,” IFAC Proceedings Volumes, vol. 35, no. 1, pp. 391–396, 2002.
 *
 * This program specifies a build script that only code generates and compiles the program, as
 * usual, but also executes the program and processes its output to generate and open a plot. You
 * have to have installed gnuplot and have it in your PATH for this script to work as expected (and
 * also cmake).
 *
 * @author Edward A. Lee
 * @author Alexander Schulz-Rosengarten
 */
target C {
  timeout: 3 secs,
  fast: true,
  cmake-include: "furuta.cmake",
  build: "./build_run_plot.sh FurutaPendulum"
}

import PendulumController from "PendulumController.lf"
import PendulumSimulation from "PendulumSimulation.lf"
import Print from "Print.lf"

main reactor {
  s = new PendulumSimulation()
  c = new PendulumController()
  p = new Print()

  s.phi, s.d_phi -> c.phi, c.d_phi
  s.theta, s.d_theta -> c.theta, c.d_theta
  c.control -> s.u

  c.control -> p.control
  c.modeID -> p.modeID
  c.energy -> p.energy
  s.theta -> p.theta
  s.phi -> p.phi
}
```

## modal_models/FurutaPendulum/PendulumController.lf

```lf
/**
 * A modal controller for a Furuta pendulum, based on the Ptolemy II model constructed by Johan Eker
 * and described in this paper:
 *
 * J. Liu, J. Eker, J. W. Janneck, and E. A. Lee, “Realistic simulations of embedded control
 * systems,” IFAC Proceedings Volumes, vol. 35, no. 1, pp. 391–396, 2002.
 *
 * @author Edward A. Lee
 */
target C

reactor PendulumController(
    h: double = 0.005,         // Sample interval
    w0: double = 6.3,
    k: double = 0.5,           // Energy multiplier to swing up.
    n: double = 0.5,           // Bound on swing up control magnitude.
    region1: double = 0.1,     // Region to exit SwingUp.
    region2: double = 0.2,     // Region to exit Stabilize.
    max_speed: double = 0.05,  // Speed to exit Catch.
    ci1: double = -1.04945717118225,
    ci2: double = -0.20432286791216,
    ci3: double = -0.00735846749875,
    ci4: double = -0.00735846749875,
    si1: double = -1.70871686211144,
    si2: double = -0.30395427746831,
    si3: double = -0.03254225945714,
    si4: double = -0.05808270221773,
    phi2: double = -7.0124562) {
  preamble {=
    #include <math.h>
    #define PI 3.14159265
    #define MIN(X, Y) (((X) < (Y)) ? (X) : (Y))
    double sign(double x) {
      return (x > 0.0) - (x < 0.0);
    }
    double restrictAngle(double theta) {
      return((fmod(fabs(theta) + PI, 2 * PI) - PI) * sign(theta));
    }
  =}

  input theta: double
  input d_theta: double
  input phi: double
  input d_phi: double

  output control: double
  output modeID: double
  output energy: double

  state phi0: double = 0.0

  initial mode SwingUp {
    reaction(theta, d_theta) d_phi -> control, modeID, energy {=
      double th = restrictAngle(theta->value);
      double E = 0.5
        * d_theta->value
        * d_theta->value
        / (self->w0 * self->w0)
        + cos(th) - 1.0;
      double c = sign(d_theta->value * cos(th));
      double out = sign(E) * MIN(fabs(self->k * E), self->n) * c;
      lf_set(control, out);
      lf_set(energy, E);
      lf_set(modeID, -1);
    =}

    reaction(theta) -> reset(Catch) {=
      if (fabs(theta->value) < self->region1) {
        lf_set_mode(Catch);
      }
    =}
  }

  mode Catch {
    reaction(theta, d_theta, phi, d_phi) -> control, modeID, energy {=
      double th = restrictAngle(theta->value);
      lf_set(control, -1.0 * (
        th * self->ci1
        + d_theta->value * self->ci2
        + (phi->value - self->phi2) * self->ci3
        + d_phi->value * self->ci4
      ));
      lf_set(modeID, 0);
      double E = 0.5
        * d_theta->value
        * d_theta->value
        / (self->w0 * self->w0)
        + cos(th) - 1.0;
      lf_set(energy, E);
    =}

    reaction(phi, d_phi) -> reset(Stabilize) {=
      if (fabs(d_phi->value) < self->max_speed) {
        lf_set_mode(Stabilize);
        self->phi0 = phi->value;
      }
    =}
  }

  mode Stabilize {
    reaction(theta, d_theta, phi, d_phi) -> control, modeID, energy {=
      double th = restrictAngle(theta->value);
      lf_set(control, -1.0 * (
        th * self->si1
        + d_theta->value * self->si2
        + (phi->value - self->phi0) * self->si3
        + d_phi->value * self->si4
      ));
      double E = 0.5
        * d_theta->value
        * d_theta->value
        / (self->w0 * self->w0)
        + cos(th) - 1.0;
      lf_set(energy, E);
      lf_set(modeID, 1);
    =}

    reaction(theta) -> reset(SwingUp) {=
      double th = restrictAngle(theta->value);
      if (fabs(th) > self->region2) {
        lf_set_mode(SwingUp);
      }
    =}
  }
}
```
